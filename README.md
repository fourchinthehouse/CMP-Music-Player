<div align="center">
  <img src="https://raw.githubusercontent.com/fourchinthehouse/CMP-Music-Player/main/docs/cmp-icon.svg" width="112" alt="CMP app icon">
  <h1>CMP</h1>
  <p>Музыка на устройстве. Собственный звук, выразительная графика и гибкое оформление.</p>
  <p>
    <img src="https://img.shields.io/badge/Android-5.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 5.0+">
    <img src="https://img.shields.io/badge/Kotlin-native-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
    <a href="https://github.com/fourchinthehouse/CMP-Music-Player/actions/workflows/android.yml">
      <img src="https://github.com/fourchinthehouse/CMP-Music-Player/actions/workflows/android.yml/badge.svg" alt="Android build">
    </a>
    <a href="https://github.com/fourchinthehouse/CMP-Music-Player/releases">
      <img src="https://img.shields.io/github/v/release/fourchinthehouse/CMP-Music-Player?display_name=tag&color=6957C8" alt="Latest release">
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-MIT-555" alt="MIT License">
    </a>
  </p>
</div>

CMP — музыкальный плеер для файлов на телефоне. В нём собственный аудиотракт, 16-полосный эквалайзер, оформление по обложке и тексты песен. Без рекламы и аналитики.

## Highlights

- **Локальная библиотека** с поиском, перемешиванием, повтором и фоновым воспроизведением.
- **Собственный аудиодвижок:** 16 полос эквалайзера, пресеты, предусилитель и независимые эффекты.
- **Экран плеера** с обложкой, анимированным спектром и четырьмя темами: Flux, Prism, Tape и Orbit.
- **Редактор тем** с импортом/экспортом JSON и отдельными настройками оформления.
- **Тексты песен** из тегов и локальных LRC/TXT-файлов или опционально из LRCLIB.
- **Системное управление музыкой** в уведомлении и на поддерживаемых гарнитурах.

<div align="center">
  <img src="https://raw.githubusercontent.com/fourchinthehouse/CMP-Music-Player/main/app/src/main/assets/stock/flux/0.jpg" width="120" alt="Flux cover art">
  <img src="https://raw.githubusercontent.com/fourchinthehouse/CMP-Music-Player/main/app/src/main/assets/stock/prism/0.jpg" width="120" alt="Prism cover art">
  <img src="https://raw.githubusercontent.com/fourchinthehouse/CMP-Music-Player/main/app/src/main/assets/stock/tape/0.jpg" width="120" alt="Tape cover art">
  <img src="https://raw.githubusercontent.com/fourchinthehouse/CMP-Music-Player/main/app/src/main/assets/stock/orbit/0.jpg" width="120" alt="Orbit cover art">
  <p><sub>Стоковые обложки для тем Flux, Prism, Tape и Orbit</sub></p>
</div>

## Privacy

Музыкальные файлы остаются на устройстве. В CMP нет рекламы и аналитики. Если включён поиск текста, приложению отправляются название трека, исполнитель и длительность в [LRCLIB](https://lrclib.net/); аудио не загружается. Автопоиск можно отключить в настройках.

## Requirements

- Android 5.0 (API 21) or later
- JDK 17
- Android SDK Platform 35

## Build

Откройте репозиторий в Android Studio или соберите приложение из терминала встроенным Gradle Wrapper:

```bash
./gradlew :app:checkAudioDsp :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

В Windows используйте `gradlew.bat` или `build.ps1`. Debug APK появится в `app/build/outputs/apk/debug/app-debug.apk`.

Release-сборка не подписывается, пока вы не настроите свои локальные учётные данные. **Не добавляйте keystore и файлы с параметрами подписи в Git.**

## Project layout

| Path | Contents |
| --- | --- |
| `app/src/main/` | Android app, audio engine, UI, and bundled fallback artwork |
| `app/src/test/` | JVM tests for audio DSP, playback, lyrics, themes, and layout |
| `artwork/` | Source artwork atlases for fallback covers |
| `themes/` | Example theme JSON files |
| `tools/` | Android API, release, and artwork helper scripts |
| `AUDIO_RESEARCH.md` | Notes on the design of the audio effects |
| `CHANGELOG.md` | Feature and release history |

## License

CMP распространяется по лицензии [MIT](LICENSE).
