# Nyx sticker library — OpenMoji expansion

Updated: 2026-11-02

## Added

- 87 new illustrated OpenMoji 17.0 stickers across faces, animals, reactions, food/nature and objects.
- Existing 48 text/emoji stickers remain unchanged; old message markers continue to decode.
- Search across Arabic names and English keywords.
- Persistent favorites and a recent-sticker list (up to 30) stored locally on-device.
- Image downloads are lazy: 72×72 thumbnails in the picker and 618×618 images inside messages. Successful downloads are cached in the app cache; offline/fetch failures fall back to the associated Unicode emoji.
- Assets are pinned to the OpenMoji 17.0.0 tag and the sender transmits only a small catalog sticker ID, not image bytes.

## Attribution and license

OpenMoji artwork is reproduced unmodified from the official hfg-gmuend/openmoji 17.0.0 release. Artwork is licensed CC BY-SA 4.0. Attribution: “OpenMoji — the open-source emoji and icon project by HfG Schwäbisch Gmünd contributors. License: CC BY-SA 4.0.” If any artwork is modified, the adapted artwork must retain the ShareAlike license. The picker includes attribution. See https://github.com/hfg-gmuend/openmoji and https://creativecommons.org/licenses/by-sa/4.0/.

## Network and privacy

- When a user opens or scrolls the OpenMoji pack, the app fetches the required PNG from the pinned GitHub raw asset path and caches it locally.
- This exposes the device IP/request metadata to GitHub's content host for requested assets. No Nyx account details, message body, recipient, or location is sent with these image requests.
- The app does not send message content to OpenMoji.
- Assets are not pre-downloaded at install time, keeping the APK smaller. If a user has not fetched an image and is offline, the sticker still renders with its Unicode fallback.

## Provider decisions

- Tenor is not integrated: Google announced the Tenor API sunset for June 30, 2026, and ended new API key signups/integrations on January 13, 2026.
- Stipop is not integrated by default: its published free plan is limited to 20 monthly sticker users and 2,000 API requests/month; wider use relies on a paid tier.
- GIPHY remains a possible optional GIF/sticker provider, but requires a developer API key, appropriate attribution (“Powered By GIPHY”), beta-rate limits and production approval/pricing as applicable. Nyx does not ship an unconfigured dependency or leak a private key in the APK.
- EmojiFYI is not needed for this release: the local catalog is searchable without making a third-party request. The system keyboard remains available for typing any Unicode emoji.

## Verification

The unit suite checks the 87-image count, unique catalog IDs, sticker message encode/decode compatibility, and asset-code syntax. Android CI validates compilation and the existing server checks remain unchanged.
