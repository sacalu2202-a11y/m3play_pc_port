# M3Play Desktop

Port pentru PC (Windows și Linux) al aplicației Android [M3 Play](https://github.com/JAY01-CYBER/M3-Play) — client YouTube Music cu Material 3, culori din copertă și versuri sincronizate. Nu folosește emulare: e o aplicație nativă de desktop scrisă în Kotlin cu Compose Multiplatform, iar sunetul e redat prin [mpv](https://mpv.io).

## Ce poate face (versiunea 1)

- Căutare (melodii, albume, artiști, playlisturi) cu sugestii
- Pagina principală YouTube Music, pagini de album / playlist / artist
- Redare cu coadă, radio automat (melodii asemănătoare), repetare, amestecare
- Versuri sincronizate (LrcLib, KuGou) — click pe un vers sare la acel moment
- Tema se colorează după coperta melodiei (sau negru pur)
- **Cache automat**: melodiile ascultate sunt salvate (implicit max. 4 GB, configurabil sau oprit)
- **Descărcări**: fișiere `.m4a` normale, cu titlu, artist, album și copertă, în `Muzică/M3Play/Artist/Album/`
- **Mod offline**: fără internet, aplicația redă doar ce e salvat și sare peste restul
- Tastele media de pe tastatură (Windows)
- Scurtături: `Spațiu` play/pauză, `Ctrl+←/→` anterioara/următoarea, `Ctrl+↑/↓` volum, `Ctrl+F` căutare, `Esc` înapoi

Login cu contul YouTube Music, sincronizare, Last.fm și Discord sunt planificate pentru etapa 2.

## Instalare

Descarcă ultima versiune din **Releases** (sau din tab-ul **Actions → ultimul build → Artifacts**):

- **Windows**: `M3Play-x.y.z.msi` (instalare) sau `M3Play-Windows-portabil.zip` (dezarhivezi și rulezi `M3Play.exe`)
- **Linux**: `m3play_x.y.z_amd64.deb` — are nevoie de `libmpv2` (`sudo apt install libmpv2`)

## Compilare

Totul se compilează automat în GitHub Actions la fiecare push. Local: JDK 21, apoi `./gradlew :desktop:run`
(pe Windows pune `libmpv-2.dll` în `desktop/resources/windows/`).

## Licență

GPL-3.0, la fel ca M3 Play / ArchiveTune. Modulele `innertube`, `lrclib` și `kugou` sunt preluate din M3 Play.
