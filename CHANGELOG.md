# Changelog

All notable changes to this project are documented here.

## [Unreleased]

- The project lives at github.com/juanenrak82 now, and its links and update checks point there. It is shared as it is, for anyone who wants to use it or carry it on.

## [0.1.4] - Pairing with a code, an eye on every secret, updates from GitHub and clear waits

This release is preliminary: the app has not been tested on a real phone. It was checked against demo monitors in GitHub Actions and pictured in an emulator.

- **Every token, password and key field has an eye:** the access token, the token of a remote server, the values of its extra headers and the password of a person are typed in one field (`SecretField`) that hides the text by default and shows it with the eye; the keyboard stays the one for passwords. The light check of the app fails when a screen builds a hidden field of its own.
- **Pairing with a one-use code, no long token to type:** the settings open with a pairing panel. The monitor (network mode, `pairing.enabled`) shows a QR code and a code of twelve letters and digits that works once; scan the QR code with the camera, press the link that opens the app, press Pair, or paste the pairing link or type the code. The monitor answers with a token that belongs to this phone alone and can be taken away alone; it is kept sealed like the access token. Typing the address and the access token stays as the other way, and signing in with a user name and password still follows when the monitor has users.
- **The refusals of a pairing have their own texts:** a code that ran out or was used, a wrong code, a monitor with no room for more phones, pairing switched off, and a paired phone whose pairing was taken away or ran out (it is told to pair again).
- **Update from GitHub, only when asked:** the new About screen shows the version and build, the licences, the author and the source, and looks for a newer version in the releases of this repository when the button is pressed (or at start, a switch that is off by default). The file is taken only from the repository and the file name in `app_config.json`, over https from GitHub hosts, with the SHA-256 that GitHub publishes; before the system installer opens, the download must have that checksum, be a package of this app with a higher version code and carry a certificate of the installed app. Nothing is installed without the confirmation of the person in the installer of Android; a download that fails any check is deleted. This updater reads only this app's own repository.
- **A slow or silent monitor no longer leaves a blank page:** while a screen waits it says so and for how long at most; a failure names the route of the monitor, the way that was used (home or a remote server) and how long the app waited; a button tries again; the home address now retries a read once when the network drops.
- **The last picture is kept, sealed, for when the monitor does not answer:** the summary, the alerts and the repositories show what was read last, with the time it was read, when the monitor times out or is out of reach (never for a refusal or a certificate problem). A switch in the settings turns it off and a button clears it; signing out, forgetting the token, pairing again and changing the address clear it too.
- **Connection details in the settings:** the last calls with their route and how long each took, slow ones marked.
- **A link `ghamon://pair` fills in the pairing:** the pairing page of the monitor offers it; it only fills in the fields and waits for Pair.
- **More tests:** 153 JVM tests in all; the new ones cover the pairing codes and links, the sealed cache, the timing of calls, the choice of release, the checks on a download and the settings of a paired phone.
- **The version code is 6:** 0.1.3 was 5.

- **The version code check reads the version name as the build makes it:** it no longer fails on a version name that differs from the source only in a trailing `.0`.
- **The build checks the version code:** continuous integration and the manual APK build fail when the version of the app changes without a strictly higher `versionCode` than the latest published release, which Android needs to offer an update.

## [0.1.3] - Remote access, strict secure connections and alerts without a connection

This release is preliminary: the app has not been tested on a real phone. It was checked against demo monitors in GitHub Actions.

- **Remote access, off by default:** next to the home address the settings can keep up to eight remote servers of three kinds, a private network (VPN such as Tailscale or WireGuard), a tunnel and an open port with TLS. A master switch keeps all of them unused until it is turned on; each server has its own name, address and sealed token. The app tries home first and then the remote servers (private network, tunnel, open port), or only the one chosen in a selector. The number of servers, the timeouts, the pause before the home address is given up and the retries are in `app_config.json`.
- **Strict secure connections:** a tunnel and an open port need `https://`; a private network accepts plain `http://` only for private addresses, the 100.64.0.0/10 range and `.ts.net` names. The certificate is always checked by the system first; an optional pin (`sha256/` plus the hash of a key of the chain, or 64 hexadecimal digits) makes the app refuse any other certificate. A certificate that fails, a wrong token or a lock-out is never worked around by trying another route, and the failure carries no address and no token.
- **Extra headers for a tunnel:** a server can send up to two extra headers, for the service token that some tunnels ask for (an id and a secret); its value is sealed like the token, and names that would change the session or the framing of the request are refused.
- **Bounded retries and clearer failures:** a read that loses the network or meets a busy gateway is tried again a few times with a growing pause; a sign-in is sent once. A timeout, an untrusted certificate and a pin mismatch each have their own text in the eight languages, and the settings show which route answered.
- **Notifications only, designed and off:** the settings show the switch of a notification relay for use without a direct connection; it cannot be turned on because the monitor has no push service yet.
- **Alerts without a connection, with what the monitor has today:** the settings remember the chat the monitor sends its alerts to by itself (Telegram, Discord, Slack, Matrix or another app) and open it with one tap from a link that is kept sealed; only `https://` and `tg://` links without a password are accepted, and the app sends nothing to the chat. The notification relay of its own stays a design, off and inactive, until the monitor has a push service.
- **A refusal of an exposed monitor says why:** the text of the refusal for an address now names both causes, a name missing from `listen.allowed_hosts` and an address outside `listen.allowed_networks`; a lock-out, a wrong token, a timeout, an untrusted certificate and a pin mismatch each have their own text.
- **More tests:** 38 JVM tests for the pin, the pinning trust manager, the retries, the routes, the saved servers, the alert channel link and the new failures.

## [0.1.2] - Safer typing and sessions, a lessons tab and code scanning

This release is preliminary: the app has not been tested on a real phone. It was checked against demo monitors in GitHub Actions and pictured in an emulator.

- **The control character pattern of the lessons linter is written with escapes** in a raw string, so the code scanner no longer reports a suspicious character range; the set of characters it finds is the same and a test fixes it.
- **Code scanning of the repository:** a CodeQL workflow reads the Kotlin of the app, the Python of the tools and the workflows every week and on each push to main; its findings are warnings in the Security tab and it does not gate merges. The Kotlin is analysed from a real compile of the debug build.
- **A lessons tab, read only and off by default:** the settings have a switch that adds a sixth tab with the lessons the monitor keeps about the failures of the CI (the ones that apply now and the whole library, each with what to do and its guard). It reads `/api/ai/lessons`, shows the text as data and never as an order, and the number of lessons one list shows is set in `app_config.json`. The text of each lesson is in the language of the monitor; the rest is in the eight languages of the app.
- **The token and the password are typed as passwords:** the phone keyboard no longer learns or suggests them; the address field uses the keyboard for addresses.
- **Plain http never goes through the proxy of the phone,** so the token of a monitor on the home network is not handed to a proxy.
- **A session that ran out is forgotten when the connection is checked,** and the settings offer to sign in again instead of still saying "signed in".
- **A late answer for a filter that is no longer chosen is dropped** on the alerts and repositories screens.
- **One form of address in German, Italian and Spanish** in all the texts of the app.
- **Newer build tools and Compose libraries:** the Compose bill of materials moves to 2026.11.01, which needs the Android 37.1 platform to compile, so the app now compiles against 37.1 (it still targets 37); the Android Gradle plugin and Gradle move to their latest patch versions.

## [0.1.1] - The app talks to the routes the monitor really serves

This release is preliminary: the app has not been tested on a real phone. It was checked against demo monitors in GitHub Actions and pictured in an emulator.

- **The screens read the real routes:** the summary asked for a status route the monitor does not have and failed whole, and the alerts, accounts and repositories were read with a shape the monitor never sends, so they stayed empty. The app now asks `/api/health`, `/api/alerts`, `/api/team/health`, `/api/ai/actions` and, for several accounts, `/api/accounts`, and each part of the summary fails by itself. An answer without the list it should have is an error, never an empty screen.
- **Signing in as the monitor asks:** the access token of the network mode travels in `X-Monitor-Access`; when the monitor also has users (team mode) the app asks for the user and password once, keeps only the session it gets back, sealed, and signs out on request. Each refusal has its own words: wrong token, address not allowed, locked out, sessions for apps switched off, no administrator yet. A change of address drops the stored token and session, so they are never sent to another host.
- **Proposals are read only:** the monitor accepts approval and rejection only on its own computer, so the approve and reject buttons are gone; the app shows the exact command, its hash, who asked and how long it has left. The links `ghamon://proposal/<id>?hash=<hex>` still open one proposal.
- **No push switch:** the monitor has no push service and no route to register a phone, so the switch and the notification permission are gone until it does.
- **The look and the pictures:** the colours of the monitor with the cards, headings, status lights and one icon per tab that the other apps of the author share, and the first screenshots, taken in an emulator against a demo monitor.
- **Tests against the real shapes:** the client is tested with answers recorded from the demo monitors, and the CI starts those monitors from a pinned commit, checks that the recorded answers still hold and runs the client and its network code against them.

## [0.1.0] - The first preliminary release: the Android client, a manual APK build and eight languages

This release is preliminary: the app has not been tested on a real phone and has never talked to a real monitor.

- **The Android client of GitHub Actions Monitor:** a Kotlin and Jetpack Compose project (Gradle wrapper, Android 8.0 and later) with five screens: summary, alerts, repositories, proposals and settings. The client of the read API v1 uses a bearer token, cursor paging, the error envelope turned into stable keys, no redirects and a limit on the size of an answer, and every path, timeout and page size is read from `app/src/main/assets/app_config.json`.
- **Proposals with four eyes and links:** a list with details, and approve or reject after a confirmation that names the content hash; the approval carries that hash, and a proposal the person created is not offered for approval when they gave their name. The links `ghamon://proposal/<id>?hash=<hex>` open one proposal and never approve anything; if the content changed since the link was made, approval is not offered.
- **Settings and push notifications:** the address of the monitor is checked (https, or http only on the home network), the token is sealed with an Android Keystore key and can be forgotten, and the device can be registered with the monitor. Push notifications are critical-only and off by default: a gate drops anything that is not critical, repeated or without an id, and the push service sits behind an interface whose implementation does nothing until a Google project exists; no Firebase file or key is in the repository.
- **A manual workflow builds the release APK:** `apk-build.yml` is started by hand (a dry run by default), compiles the release build twice from a commit that is already in main, compares the two results, checks that the APK carries the version of the manifest, that it has the expected application id and that it is unsigned, and uploads it with `SHA256SUMS`, a build manifest and a provenance attestation. No signing key exists in the workflow: the APK is signed afterwards on the maintainer's machine. With the dry run off, a draft pre-release waits for the approval of the owner.
- **Eight languages and installation notes:** every text of the app exists in English, Spanish, German, French, Italian, Japanese, Chinese and European Portuguese, with a check that the keys and placeholders are the same in all of them. The README files in the eight languages carry the notice that the release is preliminary and explain how to install and update the APK.
- **Tests and CI:** 69 unit tests on the JVM (the client, the rules, the links, the push gate and the settings), light checks of the languages, the resources, the configuration and the secrets, and tests of the repository and of the APK workflow; the CI runs the unit tests and lint with Gradle and checks that the number of tests that ran is the one stated.
- **Security of the workflows:** the dashboard notifier reads the repository, ref and commit from environment variables, so the step has nothing to inject into and passes the workflow security scan.

## [0.0.1] - The base of the repository

- **The base that every repository of the suite has:** the manifest, the README files in eight languages, this changelog, the CI workflow, the issue and pull-request templates, and the shared checks of EH3D-DOCS (the repository check and the drawers of the two README pictures).
