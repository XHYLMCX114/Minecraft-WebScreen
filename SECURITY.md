# Security Policy

WebScreen runs a real browser on the Minecraft server. Treat it as a server-side
application, not as a sandbox.

## Supported versions

| Version | Supported |
|---|---|
| 1.2.x | Yes |
| < 1.2 | No |

## Reporting a vulnerability

Please do not open a public issue for a vulnerability that could be used to
escape the browser/profile, read local files, or compromise the host. Report it
privately to the repository owner (XHYLMCX114) with:

- affected version,
- reproduction steps,
- expected and actual behavior.

## Operational guidance

- Only grant `webscreen.admin` to trusted operators.
- Keep Edge/Chrome and the server JVM updated.
- Leave `security.allow-private-addresses` disabled unless you explicitly need
  LAN pages.
- Do not sign in to sensitive accounts in the managed browser profile.
- The browser profile is stored under `plugins/WebScreen/browser-profile`.
