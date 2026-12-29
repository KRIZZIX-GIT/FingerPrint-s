# FingerPrint-s (Non-Root Universal Edition)

## What's new in v3.0-nonroot

- **Clean v3.0 release**: streamlined detection and overlay pipeline without experimental debug/HyperOS cruft.
- **Two touch detection modes** in Tools (*Распознавание нажатия*):
  - **Automatic** (*Автоматически*): standard lockscreen fingerprint touch detection for Pixel, AOSP, Samsung One UI, Nothing OS, OxygenOS/ColorOS, Evolution X, LineageOS, etc.
  - **Touch area** (*Область нажатия*): a user-positioned and resizable invisible area on the lock screen (with a dashed preview outline while editing; automatically hidden on PIN/bouncer, notification shade, and after unlock).
- **Catalog stability fix**: per-mode shader extraction, lazy base shader compilation, 2D fallback per card, and downscaled catalog wallpaper for budget GPUs.
- **Unlock deduplication**: prevents double animation starts when multiple unlock callbacks arrive within ~350 ms.
- **HyperOS / MIUI**: no longer supported in the Non-Root edition because the firmware does not pass fingerprint scanner touches to apps. Use [FingerPrint-s (Magisk Edition)](https://github.com/KRIZZIX-GIT/FingerPrint-s-Magisk) with root instead.

[Русский](#русский) | [English](#english)

## Русский

**FingerPrint-s (Non-Root Universal Edition)** — приложение для анимации разблокировки по отпечатку пальца и собственных значков сканера на экране блокировки. Работает **без root** на **Android 13–16+**: Samsung One UI, OnePlus OxygenOS / ColorOS / Realme UI, Nothing OS, Google Pixel / AOSP, Evolution X, LineageOS и crDroid.

> **Важно:** Xiaomi **HyperOS / MIUI** в Non-Root версии не поддерживается, так как система не передаёт приложениям касания сканера отпечатка. Для этих устройств используйте [FingerPrint-s (Magisk Edition)](https://github.com/KRIZZIX-GIT/FingerPrint-s-Magisk) (требуется root).

### Возможности

- 100 локальных анимаций разблокировки, которые начинаются на экране блокировки и продолжаются на главном экране (без доступа в интернет).
- Собственная картинка, GIF, эмодзи или один из встроенных векторных значков поверх сканера на экране блокировки, с круговой обрезкой, масштабированием и перемещением.
- Два способа распознавания нажатия: **Автоматически** и **Область нажатия** (настраиваемая по позиции и размеру зона).
- Точная настройка положения X/Y, размера, скорости и хвоста анимации.
- Автоматическая загрузка обоев экрана блокировки или главного экрана; можно выбрать фото из галереи.
- Автоматическое определение прошивки и ручной выбор из 7 профилей.
- Мастер настройки из 2 шагов с инструкцией по разрешению ограниченных настроек.

### Установка и настройка

1. Установите APK.
2. Откройте приложение и подтвердите или выберите прошивку.
3. Включите **Fingerprint's** в специальных возможностях. Если переключатель недоступен на Android 13–16, откройте **О приложении → три точки (⋮) → Разрешить ограниченные настройки**, затем снова включите службу.
4. Для автоматических обоев предоставьте доступ ко всем файлам или выберите фото вручную.

## English

**FingerPrint-s (Non-Root Universal Edition)** adds fingerprint unlock animations and custom fingerprint icons to the lock screen. It works **without root** on **Android 13–16+** across Samsung One UI, OnePlus OxygenOS / ColorOS / Realme UI, Nothing OS, Google Pixel / AOSP, Evolution X, LineageOS, and crDroid.

> **Note:** Xiaomi **HyperOS / MIUI** is not supported in the Non-Root edition because the system does not pass fingerprint scanner touches to apps. Use [FingerPrint-s (Magisk Edition)](https://github.com/KRIZZIX-GIT/FingerPrint-s-Magisk) (root) instead.

### Features

- 100 local unlock animations that start on the lock screen and continue onto the home screen (no network permissions).
- Custom image, GIF, emoji, or built-in vector icon over the lock screen scanner, with circular crop, zoom, and pan.
- Two touch detection options: **Automatic** and **Touch area** (user-positioned and resizable).
- Pixel-accurate X/Y positioning, sizing, playback speed, and tail controls.
- Automatic lock/home wallpaper extraction or custom photo from gallery.
- Automatic ROM detection with manual selection across 7 profiles.
- 2-step setup wizard with restricted-settings instructions.

## Credits

- by KRIZZIX & GROK
