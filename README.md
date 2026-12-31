<img src="docs/store/icon.png" width="96" alt="Phone28 icon">

# Phone28

A calm phone app for Android by [dvaosem](https://dvaosem.com): recent calls, the keypad and contact search on one screen. No ads, no accounts, no tracking. English and Slovak.

**Download:** https://github.com/dvaosem/phone28/releases/latest/download/phone28.apk (Android 10 or newer)

**Page with pictures and steps:** https://dvaosem.com/phone28/ (English and Slovak)

<p>
<img src="docs/store/1_calls.png" width="19%" alt="Recent calls and keypad">
<img src="docs/store/2_search.png" width="19%" alt="T9 search">
<img src="docs/store/3_call.png" width="19%" alt="Incoming call">
<img src="docs/store/4_menu.png" width="19%" alt="Contact menu">
<img src="docs/store/5_look.png" width="19%" alt="Skins">
</p>

## Features

- call history and keypad on one tab, the list turns into matching contacts as you type
- T9 search in names (accents do not matter) and numbers, local and international forms of a number are the same
- dual SIM: swipe a row right to call from SIM 1, left for SIM 2, a fixed SIM for a contact
- reminders to call someone back, own notifications of calls and missed calls
- after a call with an unknown number: save, block, message or search the web
- turn the phone face down to silence the ringing
- contact tools: duplicates, one format for numbers, groups, call notes
- six skins with automatic day and night, eight fonts, keypad size, your own look of the call screen
- backup of settings, contacts and call history to a file
- uses the internet only to check for and download updates from GitHub

## Install and updates

Install the APK and set Phone28 as the default phone app. New versions are offered in the app. So far it is tested on one phone, a Samsung Galaxy S26, reports from others are welcome in Issues. Releases are signed with a private key. Certificate SHA-256:

`6a9529c4d4c3a350520ebec9028f79a64276c0939b836ab06caaa6134ff24853`

The key `app/debug.keystore` in this repository is only for tests and local builds.

### Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs and updates apps straight from GitHub. [Add Phone28 to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/dvaosem/phone28), or choose *Add App* in it and enter `https://github.com/dvaosem/phone28`.

## Origin and licence

Phone28 is a modified version of [Fossify Phone](https://github.com/FossifyOrg/Phone) (commit cb71730) and the library [Fossify Commons](https://github.com/FossifyOrg/commons) 7.1.4 (folder `commons`). It is not an official Fossify app. It is made with the help of AI tools.

Main changes (December 2026): history and keypad on one screen, new search, grouping by contact, own look, icon and app ID, contact tools, backup, reminders, notices about an unofficial version and calls for donations removed.

Licence: [GPL-3.0](LICENSE). The fonts are under the SIL OFL 1.1, the texts are in [docs](docs).

---

# Po slovensky

Telefónna aplikácia pre Android: nedávne hovory, číselník a hľadanie kontaktov na jednej obrazovke.

Stránka s obrázkami a postupom: https://dvaosem.com/phone28/. V Obtainium stačí pridať adresu `https://github.com/dvaosem/phone28`.

## Čo vie

- história hovorov a číselník na jednej karte, pri písaní sa zoznam zmení na nájdené kontakty
- hľadanie T9 v menách (bez ohľadu na diakritiku) aj v číslach, 0903 a +421903 je to isté číslo
- jeden riadok na kontakt s počtom hovorov (dá sa vypnúť v nastaveniach)
- dual SIM: potiahnutie riadku doprava volá zo SIM 1, doľava zo SIM 2, predvolená SIM pre tlačidlo volania, pevná SIM pre kontakt
- správa kontaktov: karta, pridanie, úprava, fotka, narodeniny, mazanie, zdieľanie (zapisujú sa len zmenené údaje)
- skiny: Grafit, Uhlie, Hlina, Piesok, Papier a automatický Deň a noc
- ťuknutie na riadok otvorí výber funkcií; ťuknutie aj potiahnutie sa dá zmeniť v nastaveniach
- rýchla voľba, blokovanie čísel, obľúbené, vlastné farby
- osem písiem a nastaviteľná veľkosť klávesnice
- aktualizácia priamo v apke; internet používa len na kontrolu a stiahnutie novej verzie z GitHubu
- pripomienka na zavolanie, ponuka po hovore s neznámym číslom, stíšenie zvonenia otočením telefónu
- vlastné upozornenia na hovor aj zmeškaný hovor, úprava vzhľadu obrazovky hovoru
- hľadanie duplicít, zjednotenie čísel, skupiny, záloha nastavení, kontaktov a histórie
