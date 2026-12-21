-- Баннеры hero-блока: главная и шапки информационных страниц.
--
-- Один баннер может показываться на главной (show_in_home) и/или быть
-- шапкой страницы (page_key). Настройки карусели — singleton-строка id = 1.

CREATE TABLE IF NOT EXISTS banner_settings (
    id               BIGINT      PRIMARY KEY,
    autoplay_enabled BOOLEAN     NOT NULL DEFAULT TRUE,
    interval_seconds INT         NOT NULL DEFAULT 6,
    transition       VARCHAR(16) NOT NULL DEFAULT 'SLIDE',
    pause_on_hover   BOOLEAN     NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_banner_settings_interval CHECK (interval_seconds BETWEEN 2 AND 60),
    CONSTRAINT ck_banner_settings_transition CHECK (transition IN ('SLIDE', 'FADE'))
);

INSERT INTO banner_settings (id, autoplay_enabled, interval_seconds, transition, pause_on_hover)
VALUES (1, TRUE, 6, 'SLIDE', TRUE)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS banner (
    id           BIGSERIAL    PRIMARY KEY,
    eyebrow      VARCHAR(255),
    title        VARCHAR(255) NOT NULL,
    accent_word  VARCHAR(255),
    subtitle     TEXT,
    image_url    VARCHAR(1024),
    cta_text     VARCHAR(100),
    cta_url      VARCHAR(1024),
    show_in_home BOOLEAN      NOT NULL DEFAULT FALSE,
    page_key     VARCHAR(64),
    sort_order   INT          NOT NULL DEFAULT 0,
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_banner_home
    ON banner (sort_order, id)
    WHERE active = TRUE AND show_in_home = TRUE;

CREATE INDEX IF NOT EXISTS idx_banner_page
    ON banner (page_key, sort_order, id)
    WHERE active = TRUE;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM banner) THEN
        INSERT INTO banner (eyebrow, title, accent_word, subtitle, image_url,
                            cta_text, cta_url, show_in_home, page_key, sort_order, active)
        VALUES
            ('Магазин профессионального инструмента · Липецк',
             'Инструмент, который не подведёт',
             'не подведёт',
             'Удобство и надёжность, испытанное в самых тяжёлых условиях.',
             '/img/banners/hero-drill-work.webp',
             NULL, NULL, TRUE, NULL, 1, TRUE),
            ('Магазин профессионального инструмента · Липецк',
             'Всё необходимое в одном месте',
             'в одном месте',
             'Широкий выбор профессионального инструмента и оснастки для любых задач.',
             '/img/banners/hero-drill-case.webp',
             NULL, NULL, TRUE, NULL, 2, TRUE),
            ('Магазин профессионального инструмента · Липецк',
             'Ваш заказ готовится к отправке',
             'отправке',
             'Собираем, проверяем и передаём заказ в доставку.',
             '/img/banners/hero-delivery.webp',
             NULL, NULL, FALSE, 'DELIVERY', 3, TRUE),
            ('Магазин профессионального инструмента · Липецк',
             'Покупайте с уверенностью',
             'уверенностью',
             'Гарантия производителя и поддержка на всех этапах.',
             '/img/banners/hero-warranty.webp',
             NULL, NULL, TRUE, 'WARRANTY', 4, TRUE),
            ('Магазин профессионального инструмента · Липецк',
             'Поможем подобрать нужный инструмент',
             'подобрать',
             'Опытные консультанты ответят на вопросы и помогут с выбором.',
             '/img/banners/hero-help.webp',
             NULL, NULL, FALSE, 'HELP', 5, TRUE),
            ('Магазин профессионального инструмента · Липецк',
             'Решения для профессионалов и организаций',
             'профессионалов',
             'Счёт с НДС, удобные условия оплаты и доставка по согласованию.',
             '/img/banners/hero-business.webp',
             NULL, NULL, TRUE, 'BUSINESS', 6, TRUE);
    END IF;
END $$;
