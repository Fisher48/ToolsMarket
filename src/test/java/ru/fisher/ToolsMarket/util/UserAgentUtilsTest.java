package ru.fisher.ToolsMarket.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Просмотры товара не должны накручиваться ботами: по UA определяем роботов и
 * скрипты (включая отсутствующий заголовок), чтобы не засчитывать их в счётчик.
 */
class UserAgentUtilsTest {

    private static final String CHROME_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    @Test
    void realBrowserIsNotBot() {
        assertThat(UserAgentUtils.isBot(CHROME_UA)).isFalse();
    }

    @Test
    void searchEngineCrawlerIsBot() {
        assertThat(UserAgentUtils.isBot("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"))
                .isTrue();
        assertThat(UserAgentUtils.isBot("Mozilla/5.0 (compatible; YandexBot/3.0; +http://yandex.com/bots)"))
                .isTrue();
    }

    @Test
    void commandLineToolsAreBots() {
        assertThat(UserAgentUtils.isBot("curl/8.0.1")).isTrue();
        assertThat(UserAgentUtils.isBot("Wget/1.21.3")).isTrue();
        assertThat(UserAgentUtils.isBot("python-requests/2.31.0")).isTrue();
    }

    @Test
    void missingOrBlankUserAgentIsBot() {
        assertThat(UserAgentUtils.isBot(null)).isTrue();
        assertThat(UserAgentUtils.isBot("")).isTrue();
        assertThat(UserAgentUtils.isBot("   ")).isTrue();
    }
}
