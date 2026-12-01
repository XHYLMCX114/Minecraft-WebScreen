# Changelog

## 1.2.0

- WebScreen maps are now ephemeral: map data is evicted from Paper's DataStorage cache and `world/data/map_<id>.dat` is removed immediately after creation.
- Screen removal and plugin shutdown clean up their map data.
- Added `/ws cleanupmaps` to remove legacy map files for currently registered screens.
- Existing vanilla maps are not overwritten: `Bukkit.createMap()` allocates new IDs, and cleanup only targets IDs recorded in `screens.yml`.
- Screens rebind to fresh map IDs after a restart (items in item frames are updated automatically).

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
