# d6 Remote

Android-App, die Download-Links vom Handy an den [d6Downloader](https://github.com/d6njel/d6Downloader) am Linux-PC
schickt. Die Nachrichten laufen Ende-zu-Ende verschlüsselt über einen ntfy-Server. Am Router oder an der Firewall muss
nichts geöffnet werden.

Es ist eine Vorabfassung.

## Voraussetzungen

- [d6Downloader](https://github.com/d6njel/d6Downloader) ab Version 0.3.0 auf dem PC
- Handy mit Android ab 8.0
- Zum Scannen des QR-Codes: Google-Play-Dienste (sonst den Code eintippen)

## Installieren

1. Die APK `d6Remote-0.1.1.apk` aus den [Releases](https://github.com/d6njel/d6Remote/releases) auf dem Handy laden.
2. Antippen und die Installation aus unbekannter Quelle erlauben.

Prüfwerte:

| Was | SHA-256 |
|---|---|
| APK `d6Remote-0.1.1.apk` | `cd63f4b9bf6d91d4a488ab43bb6d31acc62208c52ee05a98bb27c3c46e001cda` |
| Signaturzertifikat | `764293eec25d9505657e09ac9ab0cf6638c3e4227d651b4d0fdabb9ed7ac87a2` |

### Zur Signatur (bitte lesen)

- Die APK ist mit einem **Android-Debug-Zertifikat** (`CN=Android Debug`) signiert. Sie ist nicht für den Play Store
  gedacht, und Play Protect kann vor ihr warnen.
- Wer selbst baut, bekommt eine APK mit dem eigenen Debug-Schlüssel. Sie lässt sich **nicht** als Update über die APK aus
  dem Release installieren: vorher deinstallieren und neu koppeln. Umgekehrt genauso.
- Ein späterer Wechsel auf eine richtige Signatur erzwingt ebenfalls Deinstallation und neues Koppeln.

## Koppeln

1. PC: im d6Downloader Einstellungen, Zeile **Handy**, **„Handy koppeln …“**. Das Fenster offen lassen (10 Minuten).
2. Handy: App öffnen, **QR-Code scannen**, oder den Code eintippen. Das Serverfeld nur bei eigenem ntfy-Server ausfüllen.
3. Warten, bis oben „An <PC-Name>“ steht.

Den QR-Code und den Code niemandem zeigen: Wer ihn hat, kann dem PC Links schicken, bis das Handy am PC entfernt wird.

## Benutzen

- In einer anderen App **Teilen** und **An PC senden** wählen, oder in der App einen Link einfügen und **An PC senden**.
- Am PC öffnet sich ab Werk der Hinzufügen-Dialog, nichts startet von selbst.
- Der Verlauf in der App zeigt die Rückmeldung. Es läuft kein Dienst im Hintergrund.

Mehr in [DOKUMENTATION.md](DOKUMENTATION.md) und in der
[Anleitung des d6Downloader](https://github.com/d6njel/d6Downloader/blob/main/DOKUMENTATION.md) (Abschnitt 11).

## Sicherheit und ntfy

- Standardserver ist `https://ntfy.sh`. Das ist ein **fremder Dienst**, ohne Konto benutzt und nicht Teil dieses Projekts.
- Links und Gerätenamen sind Ende-zu-Ende verschlüsselt. Der Server **sieht** aber IP-Adressen, Zeitpunkte, Größen und
  Kanalnamen, und er kann Nachrichten verwerfen oder verzögern.
- Nachrichten werden dort bis etwa 12 Stunden zwischengespeichert. Die Grenzen von ntfy.sh sind nicht nachgeprüft.
- Ein eigener ntfy-Server (nur HTTPS) ist möglich.
- Die App sendet den Header `X-Firebase: no`.
- Der QR-Scanner stammt von Google (Play-Dienste, ML Kit) und unterliegt dessen Bedingungen, siehe
  [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Selbst bauen

Gebraucht werden JDK 21 und das Android-SDK. In `local.properties` im Projektordner:

```
sdk.dir=/pfad/zum/android-sdk
d6.jdk=/pfad/zum/jdk-21
```

`d6.jdk` ist freiwillig, wenn `D6_JDK` oder `JAVA_HOME` auf ein passendes JDK zeigt. Dann:

```
./build-apk.sh [Ziel.apk]
```

Ohne Ziel entsteht `~/d6Remote.apk`. Zur Signatur siehe oben.

## Stand

**In Wirklichkeit benutzt:** Senden vom Handy zum PC über den echten Server `ntfy.sh`; die verkleinerte (R8) APK 0.1.1
funktioniert.

**Ungetestet**, unter anderem:

- Senden über Mobilfunk
- späteres Nachholen, wenn der PC aus war
- ein Gerät entfernen
- neu koppeln per QR-Code mit der APK 0.1.1
- „Links vom Handy sofort starten“ am PC
- eigener ntfy-Server und das Verhalten an den Grenzen von ntfy.sh
- Die HTTP-Verbindung der App hat keinen automatischen Test.

## Hinweis

Ein unabhängiges Projekt, das nicht zu ntfy oder Google gehört. Nur für erlaubte Inhalte gedacht; für das, was man
herunterlädt, ist man selbst verantwortlich.

## Lizenz

Für den Code dieses Projekts ist noch keine Lizenz festgelegt. Die verwendeten Fremdbibliotheken stehen mit ihren
Lizenzen in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
