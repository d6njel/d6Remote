# d6 Remote: Anleitung

Schickt Download-Links vom Handy an den d6Downloader am PC, über einen ntfy-Server (Standard `https://ntfy.sh`),
Ende-zu-Ende verschlüsselt. Anleitung zur PC-Seite, Sicherheit und Fehlerbilder:
[DOKUMENTATION.md des d6Downloader](https://github.com/d6njel/d6Downloader/blob/main/DOKUMENTATION.md), Abschnitt 11.

## 1. PC vorbereiten

[d6Downloader 0.3.1](https://github.com/d6njel/d6Downloader) installieren (siehe dessen `INSTALLATION.md`) und starten.

## 2. App auf dem Handy installieren

Die APK aus den [Releases](https://github.com/d6njel/d6Remote/releases) auf das Handy laden, antippen und die
Installation aus unbekannter Quelle erlauben. Android ab 8.0. Die APK ist nur mit einem Android-Debug-Schlüssel
signiert, die Folgen stehen in der [README](README.md#zur-signatur-bitte-lesen).

## 3. Koppeln

1. PC: Einstellungen, Abschnitt Dienste, Zeile **Handy**, **„Handy koppeln …“**. Fenster offen lassen (10 Minuten).
2. Handy: App öffnen, **QR-Code scannen**. Ohne Google-Play-Dienste: Code abtippen (Groß/klein und Bindestriche egal),
   das Serverfeld nur bei eigenem ntfy-Server ausfüllen.
3. Nach höchstens 60 Sekunden steht oben „An <PC-Name>“.

## 4. Benutzen

- In einer anderen App (Browser, Chat) **Teilen** und **An PC senden** wählen. Der kleine Dialog zeigt die Rückmeldung
  und schließt sich bei Erfolg; man darf ihn auch früher schließen. Schlägt das Senden fehl, gibt es dort
  **Erneut senden**.
- Oder in der App einfügen und **An PC senden**.
- Der Verlauf zeigt: unterwegs, wartet auf PC, angekommen (am PC bestätigen), eingereiht, teilweise, Fehler,
  abgelaufen. Nach unten ziehen fragt erneut nach Rückmeldungen. Es läuft kein Dienst im Hintergrund.
- Menü: Verbindung testen, Neu koppeln, Entkoppeln, Verlauf löschen (fragt vorher nach).

## 5. Stand

**In Wirklichkeit benutzt:** Senden vom Handy zum PC über den echten Server `ntfy.sh`; die mit R8 verkleinerte APK
(0.1.1) funktioniert.

**Ungetestet:**

- Mobilfunk
- PC aus und späteres Nachholen
- ein Gerät am PC entfernen
- neu koppeln per QR-Code mit der APK 0.1.1
- „Links vom Handy sofort starten“ am PC
- eigener ntfy-Server; Verhalten von `since`, Grenzen und Antwort 429 beim echten Server
- Die ntfy-Grenzen sind nicht an der Dokumentation von ntfy nachgeprüft.
- Die HTTP-Verbindung der App (`NtfyClient.publish/poll/listen`) hat keinen automatischen Test; geprüft sind Parser,
  Fehlertexte, Krypto, Aufteilung und Verlauf.

## 6. Bauen

Gebraucht werden JDK 21 und das Android-SDK. In `local.properties` (wird nicht eingecheckt) `sdk.dir=…` eintragen, dazu
bei Bedarf `d6.jdk=…`. Dann im Projektordner:

```
./build-apk.sh [Ziel.apk]
```

Testet und baut die Release-Variante (mit R8 verkleinert), Ergebnis ohne Angabe `~/d6Remote.apk`. Ohne `d6.jdk` gelten
`D6_JDK` bzw. `JAVA_HOME`, ohne `sdk.dir` gelten `ANDROID_HOME` bzw. `ANDROID_SDK_ROOT`. Keine Keystores einchecken.

## 7. Weitere Festlegungen

Die Einzelheiten des Protokolls stehen im Code und in der Dokumentation des d6Downloader.

- `base32lower` (Topic-Namen, Gerätekennung): dasselbe Crockford-Alphabet wie beim Code, klein geschrieben.
- Zusätzlicher Quittungs-Fehlercode `filtered`: alles durch die Regeln „Automatisch abwählen“ aussortiert.
- Testvektoren: `RemoteCryptoTest.kt` und `RemoteCryptoTests.cs` (d6Downloader) enthalten dieselben Konstanten.
  Schlüssel und Namen wurden zusätzlich unabhängig mit Python nachgerechnet.
