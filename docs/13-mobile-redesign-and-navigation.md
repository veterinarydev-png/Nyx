# Nyx — Mobile product redesign and navigation

**Date:** 2 November 2026  
**Status:** merged into main  
**Merge commit:** 27360f920bd9b92b2c91784b28f03e1c4b042315  
**Pull request:** https://github.com/veterinarydev-png/Nyx/pull/1

## Editable design files

- **Figma — source of truth, editable Android frames and reusable components:** https://www.figma.com/design/ZVwuOBDaZSimqUCkeFBCNR/
- **Canva — 7-slide visual product/design review:** https://canva.link/l5c6kaocm68rh30

The Figma file contains three pages and 21 editable 430×932 mobile screen frames.

### Page 01 — Mobile experience

1. Chats / inbox — Stories rail above the conversation list, filters and unread states.
2. Direct conversation — message thread, composer, attachment and contextual actions.
3. Groups — featured group, list filters, and quick group controls.
4. Group details — members, recent messages and group action access.
5. Settings — profile, preferences, privacy, security and account.

Reusable components:
- Story avatar with a configurable initial and editable label.
- Conversation row with name, preview, time and unread badge.
- Main navigation bar and semantic color variables.

### Page 02 — Core flows

6. First-run profile creation.
7. New conversation / contact search.
8. Story viewer.
9. Create a text Story.
10. Create a group and select members.
11. Report content with the contextual message/group reference kept out of the form.
12. Family hub.
13. Restricted management workspace.
14. Empty inbox / first-use state.

### Page 03 — Preferences and controls

15. Group quick actions.
16. Mute duration picker: 1 hour, 8 hours, 24 hours, 1 week and forever.
17. Notifications including VIP priority and quiet hours.
18. Privacy and security.
19. Devices and sessions.
20. Profile and account.
21. Notification examples: VIP, normal and muted.

## Product information architecture

The Android app uses three primary destinations:

- **Chats:** accepted direct conversations, Stories, search, archived conversations and per-chat controls.
- **Groups:** group list, member management, group conversations and group-specific controls.
- **Settings:** profile, appearance, privacy, screen protection, account and local data controls.

Stories intentionally stay within Chats rather than taking a permanent bottom-navigation slot. Admin and Family are permission/relationship-gated workspaces, not general top-level destinations for every user. Server addresses, Worker names, D1 identifiers, TURN settings and API implementation details are not presented as ordinary user-facing controls.

## Contextual chat/group actions

The same per-account preference model is used for direct chats and groups:

| Action | Behavior |
|---|---|
| Pin | Move the conversation/group up in that user's list. |
| Favorite | Mark it for quick recognition/filtering. |
| VIP | Use the high-priority notification channel for that user on that device. |
| Mute | Pause notifications for 1h, 8h, 24h, 1 week or permanently; allow unmute. |
| Report group | Submit a report from the group list's long-press/⋮ menu or from the open group's ⋮ menu. |
| Report message | Submit a report with the message and group references attached internally. |

The group action sheet can be opened by long-pressing a group row or choosing ⋮ from the group list/open group. These settings are device/account-local preferences; they do not alter notification settings for other group members.

VIP priority is a notification preference, not a promise that Android or an OEM will override system-wide Do Not Disturb, battery policy or notification permissions. FCM delivery still requires Firebase setup.

## Design system

- Dark-first midnight palette with indigo/violet primary, mint secondary and coral for destructive actions.
- Matching Light palette in Android code.
- Roboto with clear title/body/metadata hierarchy.
- Rounded surfaces, restrained borders, consistent 8dp-based spacing and touch targets.
- Arabic RTL labels for user-facing actions; internal implementation names are omitted.
- Secure dialogs preserve FLAG_SECURE behavior.

## Implementation notes

The merged Android implementation updates navigation, the Nyx light/dark palettes, Stories presentation, group menu access from group details, user-safe error copy, notification-preview privacy, a Settings guide for VIP/mute, and matching Arabic/English mute durations (1 hour, 8 hours, 24 hours, 1 week and forever).

Implemented behavior already present and retained:
- Group-row long press and group-list ⋮ open the same contextual action dialog.
- The open-group header ⋮ opens the same dialog.
- Pin, favorite and VIP are per-account flags.
- Mute supports finite durations, forever and unmute.
- Group report uses the group ID internally; message report uses the group and message IDs internally.
- The FCM client uses a higher-priority notification channel for VIP chats/groups and suppresses muted scopes. Push payloads are expected to contain routing metadata, not private message bodies.

## Design concepts not yet implemented in the APK

The Figma pages are a complete product design blueprint, not a claim that every illustrated control is already wired in Android. In particular:
- Quiet-hours scheduling and the visual notification preference sub-options are design concepts; only per-chat/group VIP, mute durations, and hide-notification-content are implemented.
- A full end-user device/session management screen and account recovery/2FA flows are not yet implemented.
- Advanced read receipts/typing states, sticker packs, offline Nearby, payments/currency/referrals and E2EE remain future work as listed in docs/04-feature-coverage.md.
- The Story flow currently supports text Stories; image/video Stories and detailed viewer/reaction analytics are not active.

## Remaining service gates

These cannot be honestly enabled by an Android UI change alone:

- **R2 media storage:** Cloudflare currently returns an account-level "Please enable R2 through the Cloudflare Dashboard" response. Object storage and attachment upload/download remain unavailable until R2 is enabled and the bucket/binding is configured.
- **Firebase/FCM:** Firebase project identifiers and service-account secret are not configured. VIP priority can be applied locally when notifications arrive, but real push delivery requires valid Firebase Android and Worker credentials.
- **TURN live media:** keep disabled until a TURN key/API token/analytics token are configured and verified. All Nyx sessions share one TURN analytics identifier; the Worker fails closed at 850 GB (hard ceiling) below Cloudflare Realtime's 1,000 GB monthly free allowance. Credentials last 15 minutes and are renewed every 5 minutes during a session; if renewal is blocked or fails, the Android client ends the session. The 1,000 GB allowance is shared with SFU, so other Realtime use on the same account also matters. This is a conservative safety mechanism, not an accounting guarantee. See https://developers.cloudflare.com/realtime/sfu/platform/pricing/ and https://developers.cloudflare.com/realtime/turn/generate-credentials/.
- **Real devices:** two-device acceptance testing remains necessary for sign-up, chat requests, groups, reports, push, privacy permissions, mute and VIP behavior.
- **Production release:** signing keys, security review, legal review, E2E testing and recovery/2FA flows are still required.

Do not enable R2, FCM or live camera/microphone by changing a visual flag or showing a button. Keep unavailable features clearly disabled until their external dependencies and safety gates are satisfied.
