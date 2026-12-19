package com.vanisetv.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Snapshots from 09/11/2026: iptv-org br.m3u (402 channels) and famelack br.json (132 entries). */
class SourcesTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private val m3u = res("br.m3u")
    private val famelack = res("famelack-br.json")

    @Test fun famelackPageResolvesToDataFile() {
        assertEquals(
            "https://raw.githubusercontent.com/famelack/famelack-data/main/tv/countries/br.json",
            Sources.resolve("https://famelack.com/tv/br")
        )
        assertEquals(Sources.DEFAULT_1, Sources.resolve(Sources.DEFAULT_1))
    }

    @Test fun eitherFormatIsDetectedFromContent() {
        assertEquals(402, Sources.parse(m3u).channels.size)
        val f = Sources.parse(famelack)
        assertEquals(132, f.channels.size + f.skippedYoutube)
        assertTrue(f.skippedYoutube > 0)
    }

    @Test fun mergeKeepsSourceOneAndAddsOnlyNewChannels() {
        val merged = Sources.merge(listOf(Sources.parse(m3u), Sources.parse(famelack)))
        assertEquals(402, merged.fromSource1)
        assertTrue("expected a handful of new channels, got ${merged.newFromSource2}", merged.newFromSource2 in 3..20)
        assertEquals(merged.fromSource1 + merged.newFromSource2, merged.channels.size)
        assertTrue(merged.channels.take(402).all { it.source == 1 })
        assertTrue(merged.channels.drop(402).all { it.source == 2 })
        // No URL appears twice across sources
        val s2urls = merged.channels.filter { it.source == 2 }.map { it.url }.toSet()
        assertTrue(merged.channels.filter { it.source == 1 }.none { it.url in s2urls })
    }

    @Test fun sourcesCanBeSwapped() {
        val merged = Sources.merge(listOf(Sources.parse(famelack), Sources.parse(m3u)))
        assertTrue(merged.channels.first().source == 1)
        assertTrue(merged.fromSource1 > 100)
        assertTrue(merged.newFromSource2 > 250)
    }

    @Test fun emptySlotIsIgnored() {
        val merged = Sources.merge(listOf(null, Sources.parse(m3u)))
        assertEquals(0, merged.fromSource1)
        assertEquals(402, merged.newFromSource2)
    }

    @Test fun sourceMarkerSurvivesTheLocalFile() {
        val merged = Sources.merge(listOf(Sources.parse(m3u), Sources.parse(famelack)))
        val text = M3u.write(merged.channels)
        assertTrue(text.contains("vanise-source=\"2\""))
        assertEquals(merged.channels.map { it.source }, M3u.parse(text).map { it.source })
    }

    private val list1 = """
        #EXTM3U
        #EXTINF:-1 tvg-id="CNNBrasil.br@SD" group-title="News",CNN Brasil (1080p)
        #EXTVLCOPT:http-user-agent=Mozilla/5.0
        https://dead.example/cnn.m3u8
        #EXTINF:-1 tvg-id="Globo.br" group-title="General",Globo
        https://one.example/globo.m3u8
    """.trimIndent()
    private val list2 = """
        #EXTM3U
        #EXTINF:-1 tvg-id="" group-title="Undefined",CNN Brasil
        https://works.example/cnn.m3u8
        #EXTINF:-1 tvg-id="" group-title="Undefined",Globo
        https://one.example/globo.m3u8
        #EXTINF:-1 tvg-id="" group-title="Undefined",Nova TV
        https://two.example/nova.m3u8
    """.trimIndent()

    @Test fun sameNameFromTheOtherSourceBecomesABackupLink() {
        val m = Sources.merge(listOf(Sources.parse(list1), Sources.parse(list2)))
        assertEquals(listOf("CNN Brasil", "Globo", "Nova TV"), m.channels.map { it.name })
        assertEquals(1, m.backupsAdded)   // Globo's link is the same, so no backup
        assertEquals(2, m.duplicates)
        val cnn = m.channels[0]
        assertEquals(listOf("https://dead.example/cnn.m3u8", "https://works.example/cnn.m3u8"), cnn.streams.map { it.url })
        assertEquals("Mozilla/5.0", cnn.streams[0].userAgent)
        assertEquals(null, cnn.streams[1].userAgent)   // the backup keeps its own headers
        assertTrue(m.channels[1].backups.isEmpty())
    }

    @Test fun backupsAndWorkingLinkSurviveTheLocalFile() {
        val m = Sources.merge(listOf(Sources.parse(list1), Sources.parse(list2)))
        m.channels[0].working = "https://works.example/cnn.m3u8"
        val text = M3u.write(m.channels)
        val back = M3u.parse(text)
        assertEquals(m.channels.map { it.streams }, back.map { it.streams })
        assertEquals("https://works.example/cnn.m3u8", back[0].working)
        assertEquals("CNN Brasil", back[0].name)
        assertEquals("CNNBrasil.br@SD", back[0].tvgId)
        // The backup line isn't kept as a player option, and the file doesn't grow on each save.
        assertTrue(back[0].extraLines.none { it.startsWith("#VANISE", true) })
        assertEquals(text, M3u.write(back))
    }

    @Test fun workingLinkIsTriedFirst() {
        val cnn = Sources.merge(listOf(Sources.parse(list1), Sources.parse(list2))).channels[0]
        cnn.working = "https://works.example/cnn.m3u8"
        assertEquals(listOf("https://works.example/cnn.m3u8", "https://dead.example/cnn.m3u8"), cnn.streams.map { it.url })
        cnn.working = "https://gone.example/x.m3u8"   // no longer one of its links: normal order
        assertEquals("https://dead.example/cnn.m3u8", cnn.streams[0].url)
    }

    @Test fun snapshotsGiveBackupLinks() {
        val m = Sources.merge(listOf(Sources.parse(m3u), Sources.parse(famelack)))
        assertTrue("expected backup links, got ${m.backupsAdded}", m.backupsAdded > 0)
        assertEquals(m.backupsAdded, m.channels.sumOf { it.backups.size })
    }

    @Test fun nameMatchingIgnoresAccentsAndPunctuation() {
        assertEquals(Sources.normalize("TV Câmara"), Sources.normalize("tv camara"))
        assertEquals(Sources.normalize("+MaisUm"), Sources.normalize("Mais Um"))
    }
}
