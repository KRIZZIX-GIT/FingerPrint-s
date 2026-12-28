# FingerPrint-s (Non-Root Universal Edition)

## What's new in v2.2

- **46 local animations**: fullscreen effects, ROM-inspired styles, and custom animations, all with live previews and no network access.
- **Speed & Tail**: global playback speed, plus an optional smooth fade-out or accelerated ending after a configurable delay.
- **Eye fullscreen preview**: hide all controls to test the selected animation over the wallpaper.
- **Fingerprint icons**: a catalog of 14 built-in vector icons, custom images/GIFs with circular cropping, and custom emoji or symbols. The icon appears only on the interactive lock screen and uses a fixed scanner touch area independent of icon size.


[Русский](#русский) | [English](#english)

## Русский

**FingerPrint-s (Non-Root Universal Edition)** — приложение для анимации разблокировки по отпечатку пальца и собственных значков сканера на экране блокировки. Работает **без root** на **Android 13–16+**: Samsung One UI, Xiaomi HyperOS / MIUI, OnePlus OxygenOS / ColorOS / Realme UI, Nothing OS, Google Pixel / AOSP, Evolution X, LineageOS и crDroid.

### Возможности

- Анимации разблокировки, которые начинаются на экране блокировки и продолжаются на главном экране.
- Собственная картинка, GIF или эмодзи поверх сканера на экране блокировки, с круговой обрезкой, масштабированием и перемещением.
- Точная настройка положения X/Y и размера по пикселям. Область срабатывания имеет фиксированный размер и не увеличивается вместе с анимацией.
- Автоматическая загрузка обоев экрана блокировки или главного экрана; можно выбрать фото из галереи.
- Автоматическое определение прошивки и ручной выбор из 8 профилей.
- Мастер настройки из 2 шагов с инструкцией по разрешению ограниченных настроек.

### Установка и настройка

1. Установите APK.
2. Откройте приложение и подтвердите или выберите прошивку.
3. Включите **Fingerprint's** в специальных возможностях. Если переключатель недоступен на Android 13–16, откройте **О приложении → три точки (⋮) → Разрешить ограниченные настройки**, затем снова включите службу.
4. Для автоматических обоев предоставьте доступ ко всем файлам или выберите фото вручную.

Без root Android может скрывать касания непосредственно по сканеру, поэтому поведение зависит от прошивки. Пользователям с root на AOSP / Pixel / LineageOS (Android 15–18) подойдёт [FingerPrint-s (Magisk Edition)](https://github.com/KRIZZIX-GIT/FingerPrint-s-Magisk).

## English

**FingerPrint-s (Non-Root Universal Edition)** adds fingerprint unlock animations and custom fingerprint icons to the lock screen. It works **without root** on **Android 13–16+** across Samsung One UI, Xiaomi HyperOS / MIUI, OnePlus OxygenOS / ColorOS / Realme UI, Nothing OS, Google Pixel / AOSP, Evolution X, LineageOS, and crDroid.

### Features

- Unlock animations that start on the lock screen and continue onto the home screen.
- Custom image, GIF, or emoji overlay on the lock screen fingerprint sensor, with a circular cropper for zooming and panning.
- Pixel-precise X/Y position and size calibration. The touch trigger area stays fixed when the animation is made larger.
- Automatic lock screen or home screen wallpaper, with an option to choose a photo from the gallery.
- Automatic ROM detection and manual selection from 8 ROM profiles.
- Two-step onboarding with a guide to allowing restricted settings.

### Installation and setup

1. Install the APK.
2. Open the app and confirm or select your ROM.
3. Enable **Fingerprint's** in Accessibility settings. If the switch is unavailable on Android 13–16, open **App Info → three dots (⋮) → Allow restricted settings**, then enable the service.
4. For automatic wallpapers, grant all-files access, or choose a photo manually.

Without root, Android may hide touches made directly on the fingerprint sensor, so behavior can vary between ROMs. Root users on AOSP / Pixel / LineageOS (Android 15–18) can use [FingerPrint-s (Magisk Edition)](https://github.com/KRIZZIX-GIT/FingerPrint-s-Magisk).

## Build / Сборка

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Credits / Авторы

- Original author / Автор оригинала: [@petrovskiytechh](https://t.me/petrovskiytechh)
- fixed by KRIZZIX & GROK
