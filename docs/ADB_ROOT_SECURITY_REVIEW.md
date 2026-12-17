# ADB / ROOT hardening notes

## ADB wireless TLS

- The first successful TLS connection after pairing must occur inside the 120-second enrollment window.
- The enrollment window is invalidated by expiry, a changed boot count, or an unavailable current boot count when the saved count exists. Re-pair to open a fresh window.
- The server certificate SHA-256 is stored as the **last observed fingerprint only**. It is not a persistent trust pin.
- AOSP ADB authenticates the paired host key on the device and intentionally does not validate the self-signed server certificate on the host. Persistently pinning that server certificate is incompatible with normal adbd certificate rotation/reconnection.
- ADB shell identity is accepted only after a successful TLS ADB handshake and an `id -u` response exactly equal to `2000`.
- Android 7–10 legacy RSA transport remains separate and unchanged.

## ADB daemon lifecycle

- Automatic cleanup no longer uses a broad `pkill -f` expression.
- A candidate is stopped only when all four real/effective/saved/filesystem UIDs are `2000`, argv contains the exact app UID, executable name matches GBMD, and `/proc/<pid>/exe` SHA-256 matches the package-provided daemon digest.
- The process is rechecked before `SIGTERM`. ROOT-owned or unverified processes are not killed. If identity cannot be established, deployment fails closed instead of launching a duplicate daemon.

## ROOT Binder boundary

- The privileged Binder checks caller UID and process UID 0.
- The decoded command is checked against `RootCatalogWhitelist` at the Binder boundary.
- `CommandRuntime` repeats the allow-list check as defense in depth.
- The existing `RootEngine` policy remains intact.

## Scope

- Device certification code was not modified.
- The Android 7–10 legacy ADB flow was not changed.
- No claim of on-device validation is made; target-device tests are still required across supported Android versions and root providers.
