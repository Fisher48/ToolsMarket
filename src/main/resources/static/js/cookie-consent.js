/* Информационное уведомление о cookie.
   На сайте используются только технические cookie, поэтому кнопка одна —
   «Понятно». Факт ознакомления храним в localStorage, а не в cookie. */
(function () {
    var STORAGE_KEY = 'cookieNoticeAcceptedVersion';
    var VERSION = '1.0';

    function readAccepted() {
        try {
            return localStorage.getItem(STORAGE_KEY);
        } catch (e) {
            return null;
        }
    }

    function saveAccepted() {
        try {
            localStorage.setItem(STORAGE_KEY, VERSION);
        } catch (e) {
            /* приватный режим или запрет localStorage */
        }
    }

    function showNotice() {
        var notice = document.getElementById('cookieNotice');
        if (!notice) return;
        notice.hidden = false;
        document.body.classList.add('cookie-notice-visible');
    }

    function hideNotice() {
        var notice = document.getElementById('cookieNotice');
        if (notice) {
            notice.hidden = true;
        }
        document.body.classList.remove('cookie-notice-visible');
    }

    function closeSettings() {
        var modalEl = document.getElementById('cookieSettingsModal');
        if (modalEl && window.bootstrap && window.bootstrap.Modal) {
            var instance = window.bootstrap.Modal.getInstance(modalEl);
            if (instance) {
                instance.hide();
            }
        }
    }

    function accept() {
        saveAccepted();
        hideNotice();
        closeSettings();
    }

    function openSettings(event) {
        if (event) {
            event.preventDefault();
        }
        var modalEl = document.getElementById('cookieSettingsModal');
        if (modalEl && window.bootstrap && window.bootstrap.Modal) {
            window.bootstrap.Modal.getOrCreateInstance(modalEl).show();
            return;
        }
        window.location.href = '/legal/cookie-policy';
    }

    document.addEventListener('DOMContentLoaded', function () {
        if (readAccepted() !== VERSION) {
            showNotice();
        }

        document.querySelectorAll('[data-cookie-accept]').forEach(function (button) {
            button.addEventListener('click', accept);
        });

        document.querySelectorAll('[data-cookie-settings]').forEach(function (link) {
            link.addEventListener('click', openSettings);
        });
    });
})();
