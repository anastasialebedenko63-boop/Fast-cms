# Fast-cms Android App (GitHub Ready)

Репозиторий Android-приложения (**Kotlin + ViewBinding + WorkManager + EncryptedSharedPreferences**) для `fast-cms.ru` с автоматическим обновлением контента при правках на хостинге и настроенным GitHub Actions workflow (`.github/workflows/android.yml`).

## Как работает автообновление при правках на хостинге
1. При открытии экрана или возврате в приложение запускается проверка ревизии сайта (`SiteSyncManager`).
2. Во время работы приложения каждые 20 секунд опрашивается `/api/site_version.php` (с fallback на `ETag` / `Last-Modified` / хэш главной страницы и анти-кэш параметром `_t`).
3. Если ревизия на хостинге изменилась, приложение очищает кэш `WebView` (`clearCache(true)`), перезагружает текущий экран с параметром `_v` и заголовками `Cache-Control: no-cache` и показывает верхний индикатор `tvSyncBanner`.
4. В фоне `NotificationsWorker` также отслеживает изменения сайта и при появлении правок отправляет системное уведомление.
