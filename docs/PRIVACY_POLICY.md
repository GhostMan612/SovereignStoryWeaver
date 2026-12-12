# SovereignStoryWeaver Privacy Policy (draft for Play Console)

Effective date: 12 December 2026 ·
Contact: [GitHub issues](https://github.com/GhostMan612/SovereignStoryWeaver/issues)
(the repository contact channel)

SovereignStoryWeaver is a book and comic reader. There are two modes, and the
free mode needs no account.

## Free offline reader (no account)

- **No account required.** You can import and read EPUB, TXT and comic
  (CBZ/CBR/CB7) files, use bookmarks and notes, and view the reading room
  without signing in.
- **Nothing leaves the device.** Book files and reading state stay on your
  device in app-private storage (`allowBackup="false"`).
- The app requests microphone access only when you choose voice input; audio
  is used for that feature and is not stored by the app.

## Optional premium / 10-day trial (Google Sign-In)

- **What is collected:** your Google Account subject identifier (`sub`), used
  to key your trial/entitlement and prevent trial abuse, plus the email shown
  in the app UI.
- **What is sent to the proxy:** the sentence or excerpt window you are
  narrating or asking about, transiently over TLS, so the proxy can generate
  speech audio or a spoiler-safe answer. Requests are authenticated with a
  Google ID token.
- **What is not retained server-side:** book prose, titles, Q&A transcripts
  and raw OAuth tokens are not stored or logged. The proxy stores only hashed
  user identifiers, entitlement state and daily usage counters (characters /
  turns) for billing and quota.
- **Payment:** subscriptions are handled by Google Play Billing; the app never
  sees card details.
- **Deletion:** signing out removes the local session; to request deletion of
  server-side entitlement data, use the contact link in the Play listing.

## What is never done

- No advertising SDKs, no selling of data, no third-party analytics sharing.
- No upload of your library or reading progress.
- No storage of narration audio on the server beyond a transient bounded
  cache.

_This draft must be reviewed and hosted at a public URL before the Play
Console submission (Data safety section: Account info / User ID - optional,
encrypted in transit, not shared for advertising)._
