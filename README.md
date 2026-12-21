# MotoTubeCodex 1.6.2 (12)

Independent Git fork of [Santolege/MotoTube 1.5.0](https://github.com/Santolege/MotoTube/tree/28460e2fb16480bf961f7246a36f529d42e4a646). The original commit history is preserved. GitHub lists this as a standalone repository.

MotoTubeCodex combines a Kotlin Android client with Rust code for speech language selection, animation timing and audience reactions. Tested on a Motorola Moto E20 running Android 11 Go.

[Download test APK](downloads/MotoTubeCodex-1.6.2.apk) · [SHA-256](downloads/SHA256SUMS.txt) · [Windows USB installer](downloads/Install-MotoTubeCodex.cmd)

The APK uses a development signature. Camera recording and chat speech were tested locally. Live publishing and automatic Studio setup remain unverified. Never include a stream key or session cookie in a bug report.

© 2026 Santolege · [MIT](LICENSE)

Android 11 Go, armeabi-v7a and arm64-v8a. Separate package com.santolege.mototubecodex.
## Проверка
Установите APK на телефоне. Для установки по USB из Windows поместите APK рядом с Install-MotoTubeCodex.cmd и запустите командный файл. Требуются ADB и разрешённая отладка USB.
В студии разрешите камеру и микрофон. Запишите короткий тестовый стрим, остановите и просмотрите запись. Тест использует файл test_stream.mp4 в кеше приложения. Новый тест заменяет предыдущую запись. Проверьте звук и переключение тем. Для озвучивания установите голоса RU, UK, EN в Android.
Начальные параметры 720p, 24 fps, 2000 кбит/с. При пропусках кадров попробуйте 480p. Эффекты на устройствах с флагом low RAM ограничены 540p. Частота их перерисовки зависит от температуры и времени обработки.
YouTube Studio и чат зависят от веб-интерфейса YouTube. При сбое автоподхвата используйте ручной ввод. Не публикуйте ключ. Часть сообщений остаётся русскоязычной. Подпись тестовая. Проверка на Moto E20 проводится без выхода в эфир. Реальный чат и сеть требуют отдельной проверки.
## Сборка
JDK 17, Gradle 8.10.2, Android SDK 35. Задайте ANDROID_HOME. Библиотеки ARM уже в app/src/main/jniLibs. Для пересборки Rust нужен rustc 1.100.1 в PATH и NDK 27.2.12479018. Выполните .\native.ps1 (экспериментальный no_core), затем gradle :app:assembleDebug. Для обновления увеличьте versionCode и versionName в app/build.gradle.kts. Используйте тот же ключ подписи. Исходная тестовая сборка выполнена напрямую Kotlin CLI, AAPT2, D8 и apksigner с локальными зависимостями MotoTube. tests.py использует Windows DLL, собранную из core.rs с экспортами JNI для теста без телефона.


## Проверка речи в студии
Удерживайте TEST около секунды. Прозвучат три примера с разными языками имени и комментария. Повторное удержание прерывает проверку. Обычное короткое нажатие запускает локальную видеозапись. Демонстрация не меняет настройки чата. Перед тестом остановите запись и эфир.
## Изменения в 1.6.1 и 1.6.2
Пустая очередь TTS ожидает события. Завершение фраз отслеживается отдельно для каждого вызова движка. Паузы после имени и после сообщения составляют 1 и 4,5 секунды соответственно. Имена с неоднозначной кириллицей могут распознаваться неверно. Демонстрация прерывается при уходе из студии, старте записи или эфира.
На Android Go для отдельных реакций без фона используется слой 432x768 вместо 540x960, на 36% меньше пикселей в кадре. Для зимних тем предел остаётся 540x960, разрешение камеры не меняется. Сугроб растёт по времени с ограничением шага при длительных задержках.
