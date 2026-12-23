# Как собрать Wave Music через GitHub с телефона

1. Создайте **Private repository** на https://github.com/new.
2. Распакуйте этот архив. В корне репозитория должны лежать `settings.gradle.kts`, `build.gradle.kts`, папка `app`, папка `gradle` и `.github`.
3. На странице репозитория нажмите **Add file → Upload files** и загрузите содержимое папки проекта (не ZIP-архив и не внешнюю папку `WaveMusic`).
4. Нажмите **Commit changes**.
5. Откройте вкладку **Actions**. Если GitHub попросит разрешить Actions, включите их.
6. Выберите workflow **Build Wave Music APK** → **Run workflow** → **Run workflow**.
7. Дождитесь зелёной галочки. Откройте завершённый запуск, внизу найдите **Artifacts** и скачайте `WaveMusic-debug-apk`.
8. Распакуйте скачанный artifact ZIP на телефоне и установите `app-debug.apk`.

Репозиторий рекомендуется оставить Private. APK debug предназначен для тестовой установки. Если сборка завершится ошибкой, откройте шаг `Build debug APK` и сохраните полный текст ошибки.

Важно: workflow использует Gradle 8.9 и JDK 17. Gradle Wrapper в исходном архиве отсутствует, поэтому GitHub Actions устанавливает Gradle сам. Успешная сборка пока не подтверждена запуском workflow.
