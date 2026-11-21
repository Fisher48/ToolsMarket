package ru.fisher.ToolsMarket.supplierimport.http;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * HTTP-клиент для сайтов поставщиков: пауза между запросами к одному хосту, таймаут и повторы при сбоях сервера.
 * 403 и 429 не повторяются и не обходятся: позиция получает ошибку «сайт заблокировал запрос».
 */
@Component
public class PoliteHttpClient {

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_ATTEMPTS = 3;

    private final long hostDelayMs;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastRequestAt = new ConcurrentHashMap<>();

    public PoliteHttpClient(@Value("${app.supplier-import.host-delay-ms:1500}") long hostDelayMs) {
        this.hostDelayMs = hostDelayMs;
    }

    public Document get(String url) throws IOException {
        String host = hostOf(url);
        IOException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            throttle(host);
            try {
                Connection.Response response = Jsoup.connect(url)
                        .userAgent(USER_AGENT)
                        .timeout(TIMEOUT_MS)
                        .followRedirects(true)
                        .ignoreHttpErrors(true)
                        .execute();
                int status = response.statusCode();
                if (status == 403 || status == 429) {
                    throw new SupplierHttpException(status, true,
                            "Сайт " + host + " заблокировал запрос (HTTP " + status + ")");
                }
                if (status >= 400) {
                    throw new SupplierHttpException(status, false,
                            "Сайт " + host + " ответил HTTP " + status + " на " + url);
                }
                return response.parse();
            } catch (SupplierHttpException e) {
                if (!e.retryable()) {
                    throw e;
                }
                last = e;
            } catch (IOException e) {
                last = e;
            }
            if (attempt < MAX_ATTEMPTS) {
                pause(hostDelayMs * attempt);
            }
        }
        throw last;
    }

    /** Один запрос к хосту за раз; следующий уходит не раньше чем через hostDelayMs после предыдущего. */
    void throttle(String host) {
        Object lock = locks.computeIfAbsent(host, h -> new Object());
        synchronized (lock) {
            long wait = lastRequestAt.getOrDefault(host, 0L) + hostDelayMs - System.currentTimeMillis();
            if (wait > 0) {
                pause(wait);
            }
            lastRequestAt.put(host, System.currentTimeMillis());
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String hostOf(String url) throws IOException {
        String host = URI.create(url).getHost();
        if (host == null) {
            throw new IOException("Некорректный URL: " + url);
        }
        return host;
    }
}
