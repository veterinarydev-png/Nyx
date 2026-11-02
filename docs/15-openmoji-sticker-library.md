# Nyx sticker library — OpenMoji expansion

Updated: 2026-11-02

## Included

- 87 illustrated OpenMoji 17.0 sticker assets across five new visual categories.
- The expanded built-in Nyx catalogue and the separate Unicode emoji panel remain available.
- Arabic/English search, favorites, recent selections, and offline fallback are supported.
- Existing sticker message IDs remain compatible; messages continue to synchronize compact catalog IDs rather than image bytes.

## Asset delivery and caching

- Assets are pinned to the official OpenMoji 17.0.0 tag and loaded only when visible in the picker or a chat.
- The picker requests 72×72 PNGs; chat bubbles request 618×618 PNGs.
- Successful assets are cached under the app cache directory. When offline or when a request fails, the corresponding Unicode emoji is shown.
- Image downloads are size-limited and code-validated before the URL is constructed.

## Attribution and license

OpenMoji artwork is reproduced unmodified from the official hfg-gmuend/openmoji 17.0.0 release. Attribution: “OpenMoji — the open-source emoji and icon project by HfG Schwäbisch Gmünd contributors. License: CC BY-SA 4.0.” If artwork is modified, the adapted artwork must retain the ShareAlike license.

Official project: https://github.com/hfg-gmuend/openmoji
License: https://creativecommons.org/licenses/by-sa/4.0/

## Privacy

A requested image fetch contacts GitHub's raw content host, which can observe the device IP address and request metadata. Nyx does not attach message content, account details, recipient information, or location to these image requests.

## Provider decisions

- Tenor is not used; Google's announced API sunset has passed.
- Stipop is not enabled by default because it requires app-specific setup and has published free-tier limits.
- GIPHY may be evaluated later as an optional provider after API-key handling, attribution, rate limits and production approval are reviewed.
- EmojiFYI is not necessary for the offline searchable local catalog.
