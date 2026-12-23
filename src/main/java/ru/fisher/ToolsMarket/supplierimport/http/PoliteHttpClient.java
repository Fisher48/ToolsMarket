package ru.fisher.ToolsMarket.supplierimport.http;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * HTTP-клиент для сайтов поставщиков: пауза между запросами к одному хосту, таймаут и повторы при сбоях сервера.
 * 403 и 429 не повторяются и не обходятся: позиция получает ошибку «сайт заблокировал запрос».
 * Картинки идут с отдельной (более короткой) паузой: их много, а нагрузка на сайт небольшая.
 */
@Component
public class PoliteHttpClient {

    public record Binary(byte[] bytes, String contentType) {
    }

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_ATTEMPTS = 3;

    private final long hostDelayMs;
    private final long imageDelayMs;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastRequestAt = new ConcurrentHashMap<>();

    @Autowired
    public PoliteHttpClient(@Value("${app.supplier-import.host-delay-ms:1500}") long hostDelayMs,
                            @Value("${app.supplier-import.image-delay-ms:300}") long imageDelayMs) {
        this.hostDelayMs = hostDelayMs;
        this.imageDelayMs = imageDelayMs;
    }

    public PoliteHttpClient(long hostDelayMs) {
        this(hostDelayMs, hostDelayMs);
    }

    public Document get(String url) throws IOException {
        return execute(url, false, 0, UnaryOperator.identity()).parse();
    }

    /** Текст ответа (JSON/JS/HTML) с увеличенным лимитом тела: стандартный лимит Jsoup — 2 МБ. */
    public String getText(String url, int maxBytes) throws IOException {
        return execute(url, false, maxBytes, connection -> connection
                .ignoreContentType(true)
                .maxBodySize(maxBytes)).body();
    }

    /** POST формы (application/x-www-form-urlencoded) как AJAX-запрос; возвращает тело ответа как текст. */
    public String postForm(String url, Map<String, String> form, String referer) throws IOException {
        return execute(url, false, 0, connection -> connection
                .method(Connection.Method.POST)
                .data(form)
                .referrer(referer)
                .header("X-Requested-With", "XMLHttpRequest")
                .ignoreContentType(true)).body();
    }

    /** Скачивает файл; если он больше {@code maxBytes}, бросает IOException. */
    public Binary getBinary(String url, int maxBytes) throws IOException {
        Connection.Response response = execute(url, true, maxBytes, UnaryOperator.identity());
        byte[] body = response.bodyAsBytes();
        if (body.length > maxBytes) {
            throw new IOException("Файл больше " + maxBytes + " байт: " + url);
        }
        return new Binary(body, response.contentType());
    }

    private Connection.Response execute(String url, boolean binary, int maxBytes,
                                        UnaryOperator<Connection> customizer) throws IOException {
        String host = hostOf(url);
        String key = binary ? "img:" + host : host;
        long delay = binary ? imageDelayMs : hostDelayMs;
        IOException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            throttle(key, delay);
            try {
                Connection connection = Jsoup.connect(url)
                        .userAgent(USER_AGENT)
                        .timeout(TIMEOUT_MS)
                        .followRedirects(true)
                        .ignoreHttpErrors(true);
                if (binary) {
                    // Jsoup молча обрезает тело по maxBodySize, поэтому просим на байт больше и сверяем длину.
                    connection.ignoreContentType(true).maxBodySize(maxBytes + 1);
                }
                Connection.Response response = customizer.apply(connection).execute();
                int status = response.statusCode();
                if (status == 403 || status == 429) {
                    throw new SupplierHttpException(status, true,
                            "Сайт " + host + " заблокировал запрос (HTTP " + status + ")");
                }
                if (status >= 400) {
                    throw new SupplierHttpException(status, false,
                            "Сайт " + host + " ответил HTTP " + status + " на " + url);
                }
                return response;
            } catch (SupplierHttpException e) {
                if (!e.retryable()) {
                    throw e;
                }
                last = e;
            } catch (IOException e) {
                if (isRedirectLoop(e)) {
                    throw e;
                }
                last = e;
            }
            if (attempt < MAX_ATTEMPTS) {
                pause(delay * attempt);
            }
        }
        throw last;
    }

    void throttle(String host) {
        throttle(host, hostDelayMs);
    }

    /** Один запрос к ключу за раз; следующий уходит не раньше чем через {@code delay} после предыдущего. */
    private void throttle(String key, long delay) {
        Object lock = locks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            long wait = lastRequestAt.getOrDefault(key, 0L) + delay - System.currentTimeMillis();
            if (wait > 0) {
                pause(wait);
            }
            lastRequestAt.put(key, System.currentTimeMillis());
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static boolean isRedirectLoop(IOException e) {
        return e.getMessage() != null && e.getMessage().contains("Too many redirects");
    }

    private static String hostOf(String url) throws IOException {
        String host = URI.create(url).getHost();
        if (host == null) {
            throw new IOException("Некорректный URL: " + url);
        }
        return host;
    }
}
