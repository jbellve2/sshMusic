package vicent.Bellver.sshmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vicent.Bellver.sshmusic.playback.parseTrackMetadata
import vicent.Bellver.sshmusic.ssh.RemoteEntry
import vicent.Bellver.sshmusic.ssh.buildBreadcrumbs
import vicent.Bellver.sshmusic.ssh.filterEntries
import vicent.Bellver.sshmusic.ssh.joinRemotePath
import vicent.Bellver.sshmusic.ssh.normalizeRemotePath
import vicent.Bellver.sshmusic.ssh.parentRemotePath

class RemoteModelsTest {

    @Test
    fun normalizeRemotePath_resolvesDotsAndSlashes() {
        assertEquals("/", normalizeRemotePath(""))
        assertEquals("/", normalizeRemotePath("/"))
        assertEquals("/home/music", normalizeRemotePath("/home//music/"))
        assertEquals("/home/music", normalizeRemotePath("/home/user/../music"))
        assertEquals("/home", normalizeRemotePath("/home/./"))
    }

    @Test
    fun parentRemotePath_stopsAtRoot() {
        assertEquals("/", parentRemotePath("/"))
        assertEquals("/", parentRemotePath("/home"))
        assertEquals("/home", parentRemotePath("/home/user"))
        assertEquals("/home", parentRemotePath("/home/user/"))
    }

    @Test
    fun joinRemotePath_handlesRootAndSubfolders() {
        assertEquals("/Música", joinRemotePath("/", "Música"))
        assertEquals("/home/user/Música", joinRemotePath("/home/user/", "Música"))
    }

    @Test
    fun buildBreadcrumbs_marksOnlyLastAsCurrent() {
        val crumbs = buildBreadcrumbs("/home/user/Música")
        assertEquals(listOf("/", "home", "user", "Música"), crumbs.map { it.label })
        assertEquals(listOf("/", "/home", "/home/user", "/home/user/Música"), crumbs.map { it.path })
        assertEquals(listOf(false, false, false, true), crumbs.map { it.isCurrent })

        val root = buildBreadcrumbs("/")
        assertEquals(1, root.size)
        assertTrue(root.single().isCurrent)
    }

    @Test
    fun filterEntries_ignoresCaseAndAccents() {
        val entries = listOf(
            RemoteEntry("Música", "/Música", true, 0, null),
            RemoteEntry("Cançó de prova.mp3", "/Cançó de prova.mp3", false, 100, null),
            RemoteEntry("Ambient", "/Ambient", true, 0, null)
        )
        assertEquals(listOf("Música"), filterEntries(entries, "musica").map { it.name })
        assertEquals(listOf("Cançó de prova.mp3"), filterEntries(entries, "CANCO").map { it.name })
        assertEquals(listOf("Ambient"), filterEntries(entries, "amb").map { it.name })
        assertTrue(filterEntries(entries, "zzz").isEmpty())
        assertEquals(entries, filterEntries(entries, "   "))
    }

    @Test
    fun parseTrackMetadata_extractsArtistAndTitle() {
        val withArtist = parseTrackMetadata("The Midnight - Sunset.mp3")
        assertEquals("Sunset", withArtist.title)
        assertEquals("The Midnight", withArtist.artist)

        val withEnDash = parseTrackMetadata("Daft Punk – Veridis Quo.mp3")
        assertEquals("Veridis Quo", withEnDash.title)
        assertEquals("Daft Punk", withEnDash.artist)

        val withoutArtist = parseTrackMetadata("Cançó de prova.mp3")
        assertEquals("Cançó de prova", withoutArtist.title)
        assertEquals(null, withoutArtist.artist)

        val multipleDashes = parseTrackMetadata("Artista - Títol - Remix.mp3")
        assertEquals("Artista", multipleDashes.artist)
        assertEquals("Títol - Remix", multipleDashes.title)

        assertFalse(parseTrackMetadata(".mp3").title.isEmpty())
    }
}
