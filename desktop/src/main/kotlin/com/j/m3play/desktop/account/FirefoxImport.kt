package com.j.m3play.desktop.account

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.OsType
import java.io.File
import java.sql.DriverManager

/**
 * Preia login-ul YouTube din Firefox (Firefox nu cripteaza cookie-urile, spre deosebire de Chrome/Edge).
 * Util mai ales pe Linux Mint, unde Firefox e browserul implicit.
 */
object FirefoxImport {
    private const val TAG = "FirefoxImport"

    private fun profileRoots(): List<File> {
        val home = File(System.getProperty("user.home"))
        return when (AppPaths.os) {
            OsType.WINDOWS -> listOfNotNull(System.getenv("APPDATA")?.let { File(it, "Mozilla/Firefox/Profiles") })
            OsType.MAC -> listOf(home.resolve("Library/Application Support/Firefox/Profiles"))
            OsType.LINUX -> listOf(
                home.resolve(".mozilla/firefox"),
                home.resolve("snap/firefox/common/.mozilla/firefox"),
                home.resolve(".var/app/org.mozilla.firefox/.mozilla/firefox"),
                home.resolve(".config/mozilla/firefox"),
            )
        }.filter { it.isDirectory }
    }

    /** Bazele de date cu cookie-uri ale tuturor profilurilor Firefox, cel mai recent folosit primul. */
    private fun cookieDbs(): List<File> =
        profileRoots().flatMap { root -> root.listFiles()?.toList().orEmpty() }
            .map { it.resolve("cookies.sqlite") }
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }

    fun isAvailable(): Boolean = cookieDbs().isNotEmpty()

    /** Intoarce sirul de cookie-uri YouTube daca utilizatorul e logat in Firefox, altfel null. */
    fun readYouTubeCookie(): String? {
        runCatching { Class.forName("org.sqlite.JDBC") }
        for (db in cookieDbs()) {
            // Firefox tine baza blocata cat ruleaza: lucram pe o copie (cu jurnalul WAL)
            val tmpDir = AppPaths.tempDir().resolve("ff-cookies").apply { deleteRecursively(); mkdirs() }
            val copy = tmpDir.resolve("cookies.sqlite")
            try {
                db.copyTo(copy, overwrite = true)
                db.resolveSibling("cookies.sqlite-wal").takeIf { it.exists() }?.copyTo(tmpDir.resolve("cookies.sqlite-wal"), overwrite = true)
                val parts = LinkedHashMap<String, String>()
                DriverManager.getConnection("jdbc:sqlite:${copy.absolutePath}").use { conn ->
                    conn.prepareStatement(
                        "SELECT name, value FROM moz_cookies WHERE (host = '.youtube.com' OR host LIKE '%.youtube.com' OR host = 'youtube.com') " +
                            "AND (originAttributes IS NULL OR originAttributes = '') ORDER BY lastAccessed",
                    ).use { st ->
                        st.executeQuery().use { rs ->
                            while (rs.next()) parts[rs.getString(1)] = rs.getString(2)
                        }
                    }
                }
                if (parts.containsKey("SAPISID") || parts.containsKey("__Secure-3PAPISID")) {
                    Log.i(TAG, "Am gasit login YouTube in ${db.parentFile.name} (${parts.size} cookie-uri)")
                    return parts.entries.joinToString("; ") { "${it.key}=${it.value}" }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Nu am putut citi ${db.absolutePath}", t)
            } finally {
                tmpDir.deleteRecursively()
            }
        }
        return null
    }

    /** Conecteaza contul din Firefox. Intoarce un mesaj pentru utilizator. */
    fun importAndLogin(): Pair<Boolean, String> {
        if (!isAvailable()) return false to "Nu am găsit Firefox pe acest calculator."
        val cookie = readYouTubeCookie()
            ?: return false to "Nu ești conectat la YouTube în Firefox. Deschide music.youtube.com în Firefox, conectează-te, apoi încearcă din nou."
        Account.login(cookie, null, null)
        return true to "Conectat cu contul din Firefox."
    }
}
