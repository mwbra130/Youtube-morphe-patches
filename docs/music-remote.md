# Music Remote

Music Remote lets a Windows PC or Chromebook control the YouTube Music player that is already running on an Android phone. The phone remains the audio source; this feature does not cast or move playback to the computer.

## Setup

1. Apply the **Jam queue sharing** patch when building the YouTube Music APK.
2. Open YouTube Music settings and enable **Music Remote**.
3. Open **Connect to computer**. Keep the phone on Wi-Fi and note the URL and six-digit code.
4. On the computer, open the URL in a browser on the same trusted Wi-Fi network and enter the one-time code.
5. Use the page to play or pause, seek, skip, play a queue item, add a video by URL or ID, move an item up, and remove an item.

The code expires after ten minutes and is consumed by a successful pairing. One browser session is allowed at a time. Use **Revoke browser access** on the phone or **Unpair this browser** on the web page to revoke it. Tokens are held in memory by the phone and in the browser tab's session storage; restarting YouTube Music invalidates the pairing.

## Architecture

- `RemoteControlServer` binds a small HTTP server to a private IPv4 address on a Wi-Fi-like interface and serves the bundled web page.
- `RemoteControlProtocol` owns the operation allow-list, six-digit code generation, high-entropy bearer tokens, and constant-time secret comparison.
- `JamBridgeService.remoteCall` forwards authenticated requests into the existing Jam snapshot and command implementation. It does not duplicate native queue or MediaSession logic.
- The browser refreshes state every three seconds while visible and every twelve seconds while hidden. Playback position is interpolated locally between snapshots.
- The listener uses bounded client concurrency, bounded request headers and bodies, same-host and same-origin checks, no CORS grants, no persistent token, and no wake lock or foreground service.

## Network and security limitations

This version uses plain HTTP on the local network. The six-digit code and session token are therefore not encrypted in transit. Only use it on a trusted private Wi-Fi network; do not pair on public, guest, or otherwise untrusted networks. Host and Origin checks reduce cross-site and DNS-rebinding exposure, but they do not replace transport encryption or protect against another device that can monitor the same network.

The server binds to a private Wi-Fi IPv4 address rather than listening on every interface. Client isolation on some routers can still prevent the computer from reaching the phone. The computer and phone must be on the same reachable LAN.

On Android 17 devices, apps targeting API 37 or later need the `ACCESS_LOCAL_NETWORK` runtime permission. The patch adds that permission only when the target SDK declared in the patched manifest is 37 or later, and the connection screen requests it when needed.

The feature only controls the phone's current native YouTube Music queue and MediaSession. It does not provide account search, discovery, casting, or control over another playback device. Jam's existing local-playback restrictions still apply.

## Battery behavior

The phone does not poll itself for remote state. The server waits for incoming connections and handles browser requests only when a connected page asks for an update or sends a command. The browser polls less often when its tab is hidden. No wake lock is acquired and no foreground service is started. Actual battery impact still needs measurement on a physical phone and representative Wi-Fi networks.

## Tests

`RemoteControlProtocolTest` covers the remote-operation allow-list, pairing-code format, token generation, and constant-time secret comparison. The Android extension and patcher still need to be built and tested against a supported YouTube Music APK; the repository API session does not provide a local Android SDK/emulator build environment.