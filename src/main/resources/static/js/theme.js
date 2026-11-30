/* Переключатель темы. Подключать в <head> каждой страницы ДО site.css,
   чтобы тема применилась до отрисовки (без вспышки). */
(function () {
    var KEY = 'theme';
    var root = document.documentElement;

    function read() {
        try { return localStorage.getItem(KEY); } catch (e) { return null; }
    }
    function write(v) {
        try { localStorage.setItem(KEY, v); } catch (e) { /* приватный режим */ }
    }
    function apply(theme) {
        root.setAttribute('data-theme', theme);
        root.setAttribute('data-bs-theme', theme); // Bootstrap 5.3 перекрасит свои компоненты
        var buttons = document.querySelectorAll('.theme-toggle');
        for (var i = 0; i < buttons.length; i++) {
            buttons[i].setAttribute('aria-pressed', theme === 'light' ? 'true' : 'false');
            buttons[i].setAttribute('aria-label',
                theme === 'light' ? 'Включить тёмную тему' : 'Включить светлую тему');
        }
    }

    var saved = read();
    // По умолчанию тёмная. Если хотите брать системную: matchMedia('(prefers-color-scheme: light)')
    var current = (saved === 'light' || saved === 'dark') ? saved : 'light';
    apply(current);

    window.toggleTheme = function () {
        current = current === 'dark' ? 'light' : 'dark';
        write(current);
        apply(current);
    };

    document.addEventListener('DOMContentLoaded', function () { apply(current); });
})();
