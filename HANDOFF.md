# MusicPlayer: рабочий контекст

Обновлено: 2026-12-31. Репозиторий: <https://github.com/Artem389/MusicPlayer>. Ветка `main`, лицензия MIT.

## Где мы

Android-плеер локальной музыки на Java и XML. Flutter, Kotlin и Compose не используются. Цель: довести до конца функции из принятого плана. Текущий рабочий коммит: `5ebfd6e`.

## Стек и окружение

- Java 17+, сборка проверена на встроенном JDK 21 Android Studio.
- Android SDK: `E:\My_file\Android\Sdk`.
- Gradle wrapper 8.14, Android Gradle Plugin 8.13.2.
- `compileSdk` и `targetSdk` 36, `minSdk` 23.
- Сборка: `$env:JAVA_HOME='E:\My_file\Android\Android Studio\jbr'; .\gradlew.bat assembleDebug`.
- APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Тестовый AVD: `MusicPlayerTest`, Android 16 (API 36), порт `5556`.
- Тестовые файлы: `testdata/`, в git не попадают.

## Тестовые устройства

- Использовать только AVD `MusicPlayerTest` и только на компьютере.
- ТВ-приставка `192.168.28.229:5555` (Superwave TV, Android 6) не является тестовым устройством. MusicPlayer с неё удалён, туда больше не устанавливать.
- AVD `PlanerTest` не использовать. Один раз я случайно вышел из MusicPlayer в Planer и, возможно, добавил точку в его `NewTop`. Этот AVD больше не трогать.
- Новый AVD создаётся так:
  `avdmanager create avd -n MusicPlayerTest -k "system-images;android-36;google_apis_playstore;x86_64" -d pixel_6`

## Что уже работает

- Сканирование `MediaStore.Audio` при входе, метаданные, запасное чтение тегов через `MediaMetadataRetriever`, обложки из встроенных изображений.
- Три категории: `CATEGORY_MUSIC`, `CATEGORY_HIDDEN`, `CATEGORY_OTHER`; счётчики и общий счётчик.
- Ручной перенос между категориями, избранное.
- Поиск по названию, исполнителю и альбому; фильтры: избранное, автор, дата добавления/изменения, диапазон дат; сортировка по алфавиту и датам.
- Media3 ExoPlayer, `MediaSessionService`, мини-плеер, полноэкранный плеер, перемотка, очередь, медиауведомление.
- Автоскрытие уведомления через выбранное время после паузы и ухода приложения в фон; `AppVisibility` считает открытые Activity.
- Настройка игнорируемых расширений.
- Плейлисты: создание, удаление, добавление/удаление треков, просмотр.
- «Поделиться», путь и копирование пути, удаление через системное подтверждение (`MediaStore.createDeleteRequest` на API 30+).
- Записи Room версии 3 с миграциями 1→2 и 2→3.

## Структура

- `data/Track.java`, `TrackDao.java`, `AppDatabase.java` — библиотека и миграции.
- `data/AudioScanner.java` — `MediaStore` и запасное чтение тегов.
- `data/MediaClassifier.java` — автоматическое определение «Прочих».
- `data/TrackRepository.java` — скан и пользовательское состояние.
- `data/Playlist*.java` — плейлисты.
- `data/CoverLoader.java` — кэш обложек.
- `playback/PlaybackService.java` — Media3 и уведомление.
- `ui/LibraryFragment.java` — главный экран, поиск, фильтры, действия с треком.
- `ui/PlaylistsFragment.java` — список и детальный режим плейлиста.
- `ui/SettingsFragment.java` — настройки.
- `MainActivity.java`, `FullPlayerActivity.java` — плеер и навигация.

## Проверка

1. Запустить AVD:
   `emulator -avd MusicPlayerTest -port 5556 -no-snapshot-save -no-boot-anim -gpu swiftshader_indirect`
2. Дождаться `adb -s emulator-5556 shell getprop sys.boot_completed` = `1`.
3. Установить:
   `adb -s emulator-5556 install -r app\build\outputs\apk\debug\app-debug.apk`
4. Выдать разрешения:
   `adb -s emulator-5556 shell pm grant com.artem389.musicplayer android.permission.READ_MEDIA_AUDIO`
   `adb -s emulator-5556 shell pm grant com.artem389.musicplayer android.permission.POST_NOTIFICATIONS`
5. Положить `testdata` в `/sdcard/Music/`, затем:
   `adb -s emulator-5556 shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Music/<file>`
6. Запустить:
   `adb -s emulator-5556 shell am start -n com.artem389.musicplayer/.MainActivity`
7. Проверить UI: `adb -s emulator-5556 shell uiautomator dump /sdcard/window.xml` и `adb pull`.
8. `adb screencap` на этом AVD может вернуть чёрный кадр. Для скриншота окна снимать рабочий стол и обрезать окно эмулятора.

Важно: перед координатными нажатиями проверять, какое приложение на переднем плане. Два раза «назад» могут вывести из приложения в другое приложение.

## Что дальше

1. Экспорт и импорт: `MusicPlayerBackup/music/`, `backup.json`, `.nomedia`, `README.txt`; сохранить настройки, избранное, категории, плейлисты и тексты.
2. GitHub Releases и проверка обновлений; release-подпись; сохранение данных при установке поверх.
3. Текст песни: встроенные теги, `.lrc`, LRCLIB по кнопке, локальный кэш.
4. Локальная «Волна» по своим трекам.
5. FTS для поиска, если LIKE начнёт тормозить.

## Решения и ограничения

- Видео, перемещение файлов, RuStore и отдельный навык дизайна не делаем.
- Поиск сейчас на `LIKE` по `searchText`, не FTS.
- Плейлист пока не переименовывается; порядок треков пока не перетаскивается.
- Запись `backup.json` и импорт ещё не реализованы.
- Release-ключ и GitHub Actions ещё не настроены.
- Пользовательские данные должны переживать обновление приложения. При изменении схемы Room обязательно поднимать версию и добавлять миграцию.

## Грабли

- `ColorStateList` находится в `android.content.res`, не в `android.graphics`.
- `MediaMetadataRetriever.release()` может бросить `IOException`.
- В миграции нельзя добавлять `NOT NULL` колонку с default, если сущность ожидает nullable: Room скажет `Migration didn't properly handle`.
- Сразу после `adb push` теги в `MediaStore` могут быть пустыми; нужен повторный скан или запасное чтение тегов.
- Не использовать `MediaStore.Audio.Media.IS_MUSIC` как обязательный признак: на новых AVD колонка может быть `NULL`.
- `MediaSessionService` должен быть с `foregroundServiceType="mediaPlayback"`, а для Android 13+ нужно разрешение уведомлений.
- Личные файлы и `testdata/` не коммитить.
