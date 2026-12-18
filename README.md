# Kompendium

Ein Wikipedia-Leser für das [Mudita Kompakt](https://mudita.com/products/phones/mudita-kompakt/):
schwarz-weiß, ruhig und zum Umblättern gemacht. Artikel werden wie ein E-Book gelesen: eine Übersicht
mit Titel, Zusammenfassung und den Kapiteln als Knöpfe, dann Kapitel für Kapitel, Seite für Seite.

| Home | Artikel | Kapitel | Menü |
|---|---|---|---|
| ![Home](docs/screenshots/01-home.png) | ![Artikel](docs/screenshots/05-artikel-start.png) | ![Kapitel](docs/screenshots/09-kapitel-2.png) | ![Menü](docs/screenshots/04-menue.png) |

## Funktionen

- **Vier Reiter:** Home, Suche, Tabs, Menü. Die Reiterleiste ist standardmäßig immer sichtbar, auch beim
  Lesen; im Menü lässt sie sich auf die vier Hauptseiten beschränken.
- **Home:** Knopf zur Suche und die ersten drei Meldungen aus „In den Nachrichten“ der Wikipedia-Hauptseite.
  Eine Meldung zeigt ihre Artikel als Knöpfe.
- **Artikel:** Übersicht mit Titel, Bild, der ganzen Einleitung und den Abschnitten als Knöpfe im
  Mudita Mindful Design. Literatur, Weblinks und Einzelnachweise stehen getrennt als „Anhang“.
  Die Infobox wird zum Kapitel „Steckbrief“.
- **Kapitel wie im E-Book:** Die Kopfzeile nennt Nummer und Namen des Kapitels, die umrandeten Knöpfe
  „← K1“ und „K3 →“ führen zum vorigen und nächsten Kapitel; im ersten Kapitel führt der linke Knopf
  zur Übersicht. Tippen auf den Titel führt ebenfalls zur Übersicht. Die Seitenzahl steht unten.
- **Blättern wie in der Bibel-App für das Kompakt:** Der Text wird an Zeilengrenzen in Seiten geteilt,
  eine Überschrift steht nie allein am Seitenende. Umgeblättert wird durch Wischen (nach links oder oben
  vor, nach rechts oder unten zurück) oder mit den Lautstärketasten. Am Ende einer Seite geht es ins
  nächste Kapitel, zurück landet man am Ende des vorigen.
- **Links** sind gestrichelt unterstrichen und öffnen den Artikel im selben Tab; „Zurück“ führt zur vorigen Stelle.
- **Tabs** behalten Kapitel und Seite und sind ohne Internet lesbar.
- **Bilder** lassen sich ein- und ausschalten; standardmäßig sind sie eingeklappt und werden mit
  „Bild anzeigen“ geladen.
- **Satz:** Der Artikeltext steht im Blocksatz und wird nach den Regeln der Artikelsprache getrennt;
  beides lässt sich im Menü einzeln abschalten.
- **Menü:** Bilder, Reiterleiste, Lautstärketasten (leiser oder lauter blättert weiter, aus),
  Blocksatz, Silbentrennung, Schriftgröße, Sprache der Wikipedia, Zwischenspeicher leeren, Über.

## Bauen

Benötigt JDK 17 oder neuer und das Android SDK (compileSdk 37).

```sh
./gradlew :app:assembleDebug          # Debug-APK
./gradlew :app:testDebugUnitTest      # Tests; Bildschirmfotos landen in app/build/shots
```

Für eine signierte Release-APK werden die Schlüsseldaten als Gradle-Eigenschaften übergeben:

```sh
./gradlew :app:assembleRelease -Pkompendium.storeFile=… -Pkompendium.storePassword=… \
  -Pkompendium.keyAlias=… -Pkompendium.keyPassword=…
```

## Technik

Kotlin, Jetpack Compose und [Mudita Mindful Design](https://github.com/mudita/MMD) (MMD) für die
Bedienelemente. Die Artikel kommen als Parsoid-HTML über die REST-Schnittstelle der Wikipedia
(`/w/rest.php/v1/page/{Titel}/html`) und werden mit Jsoup in Absätze, Listen, Bilder und Tabellenzeilen
zerlegt; die Nachrichten stammen aus dem Feed `/api/rest_v1/feed/featured`. Bilder lädt Coil, das Netz
OkHttp.

## Inhalte

Die Texte der Wikipedia stehen unter der Lizenz
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.de); die App nennt in jedem Artikel
Quelle und Lizenz. Die Bildschirmfotos oben zeigen Auszüge aus den Artikeln „Honigbienen“ und aus
„In den Nachrichten“ der deutschsprachigen Wikipedia. Wikipedia ist eine eingetragene Marke der
Wikimedia Foundation; Kompendium ist kein Angebot der Wikimedia Foundation.
