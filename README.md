# Confluo

Native Android-app (Kotlin, Jetpack Compose) die sms, e-mail en meldingen van chatapps in één inbox samenbrengt.
Geen advertenties, geen tracking, geen eigen server.

## Downloaden (Android 8.0 of nieuwer)
| Versie | Inhoud |
|---|---|
| **[Confluo Lite](https://github.com/Sjefke123/confluo/raw/main/releases/Confluo-Lite.apk)** | WhatsApp, Discord, Telegram en meer via hun website in de app, e-mail, gekozen contacten, teams. Leest geen sms, meldingen of adresboek. |
| **[Confluo volledig](https://github.com/Sjefke123/confluo/raw/main/releases/Confluo.apk)** | Alles, met toegang tot sms en meldingen. |

Zegt je telefoon **"App not installed"** bij de volledige versie? Google Play Protect blokkeert apps die je via een browser
installeert en die sms of meldingen willen lezen. Installeer dan Lite, of zet de volledige versie erop met een computer:
`adb install Confluo.apk`.

Vroege versie. Lite draait op een RedMagic 11 Air; de volledige versie is alleen in emulators (Android 11 en 16) geïnstalleerd. MMS werkt niet.

## Bouwen
JDK 17 of nieuwer en Android SDK 36.

    ./gradlew test                  # unit-, mail- en schermtests
    ./gradlew assembleRelease       # app/build/outputs/apk/release/
    ./gradlew assembleLite          # zonder sms en meldingentoegang

Ondertekenen: zet `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) in de hoofdmap. Niet committen.
Blokkeert je netwerk de download van Robolectric, geef dan `-ProbolectricDir=<map met android-all-jar>` mee.

## Modules
`app` (schermen, mailsync, back-up) · `core` (model, database, instellingen, sleutelkluis, meldingen) · `design` ·
`mail` (IMAP/SMTP, OAuth2) · `sms` · `bridge` (meldingentoegang) · `contacts` · `discord` · `ai` · `backup`

## Werkt
| Onderdeel | Hoe |
|---|---|
| Universele inbox | filters, zoeken, vastzetten, favoriet, archief, prullenbak, verbergen, spam, categorieën |
| E-mail | IMAP/SMTP, meerdere accounts, mappen, ster, verplaatsen, bijlagen, Cc/Bcc, concepten, gepland verzenden, handtekening |
| Sms | importeren, ontvangen, versturen, standaard sms-app, antwoorden vanuit de melding |
| Apps in de app | De officiële websites van WhatsApp, Discord, Telegram, Instagram, Messenger, Outlook en Yahoo; bellen voor zover de website dat ondersteunt. Gmail opent in de browser. Eén knop leidt je langs alle logins. Een gesprek loopt door met het scherm uit. Meldingen van die websites komen in de inbox zolang Confluo open is |
| Bijwerken | Instellingen › Controleren op updates: downloadt, controleert (SHA-256) en installeert in de app, alleen na een tik. Zoekt één keer per dag zelf (uit te zetten) |
| Chatapps | WhatsApp, Telegram, Signal, Discord, Messenger, Instagram, Slack, Teams via Android-meldingstoegang |
| Contacten en teams | Android-adresboek, duplicaten samengevoegd, eigen teams, team-mail (Bcc) en team-sms |
| Privacy | app-vergrendeling, blokkeren van schermafbeeldingen, geen externe inhoud in mail, sleutels in Android Keystore |
| Back-up | versleuteld exportbestand (AES-256-GCM), zonder wachtwoorden en tokens |

## Heeft iets van jou nodig
| Onderdeel | Wat |
|---|---|
| Gmail, Yahoo, iCloud | app-wachtwoord |
| Outlook / Microsoft 365 | gratis eigen app-registratie in Microsoft Entra (client-ID, redirect `confluo://oauth`) |
| Discord profiel en servers | gratis eigen Discord-applicatie (public client, zelfde redirect) |
| AI-assistent | eigen Anthropic API-sleutel (betaald) |

## Kan niet door beperkingen van het platform
- Persoonlijke WhatsApp-, Signal-, Messenger- en Instagram-chats via een API. Via meldingen: alleen nieuwe berichten,
  geen geschiedenis en geen media, en antwoorden alleen zolang de app een antwoordactie meegeeft.
- Discord-DM's of kanalen lezen of sturen met een gebruikersaccount (self-bots zijn verboden).
- Proton Mail: IMAP loopt via Proton Mail Bridge, die niet op Android draait.
- RCS: geen toegang voor apps van derden.

## Nog niet gebouwd
- MMS en groeps-mms. **Als Confluo de standaard sms-app is, gaan mms-berichten verloren.**
- Eigen Confluo-account (Google-/Apple-login, passkeys, 2FA) en synchronisatie tussen apparaten: vereist een server.
- WhatsApp Business Cloud API, Telegram (TDLib), Slack- en Teams-API's.
- Directe push voor e-mail (nu elke 15 minuten of handmatig), OAuth voor Gmail, HTML-editor, mailfilters/regels,
  automatische downloads, eigen achtergronden, blur-effecten, Engelse vertaling.

## Getest
Unit-tests, de mailclient tegen een lokale IMAP/SMTP-server en een doorloop van de schermen in Robolectric.
Inloggen bij Discord in het tabblad Apps werkt op een echt toestel. **Niet getest:** bellen, bestanden opslaan en bijwerken op een
echt toestel, echte Gmail- of Outlook-accounts, sms, meldingentoegang en biometrie.
