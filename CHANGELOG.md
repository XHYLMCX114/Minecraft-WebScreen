# Changelog

## 1.1.0

- Added same-tab navigation for `target="_blank"` links and `window.open(url)`.
- Added current-page tracking (`/ws info` shows the active URL).
- `/ws reload` now reloads the current page instead of the configured start URL.
- Added startup banner and `/ws about`.
- Authors: XHYLMCX114, DeepSeek.
- License: MIT.

## 1.0.0

- Initial release.
- Paper 1.21.11, Java 21.
- Server-side Edge/Chrome via CDP, map-tile rendering, click/scroll/text interaction.
- `render-width` logical viewport (default 1280) for desktop-width pages.
- Screen persistence in `screens.yml`.
