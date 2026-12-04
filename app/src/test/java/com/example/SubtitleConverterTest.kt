package com.example

import com.example.playback.SubtitleConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleConverterTest {

    @Test
    fun `parse SRT and shift delay to WebVTT`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,500
            Hello PD Player

            2
            00:00:04,000 --> 00:00:06,000
            Second line
        """.trimIndent()

        val cues = SubtitleConverter.parseToCues(srt, "srt")
        assertEquals(2, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals("Hello PD Player", cues[0].text)

        val vtt = SubtitleConverter.convertToWebVtt(srt, "srt", delayMs = 500L)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.000"))
    }

    @Test
    fun `parse VTT with UTF-8 BOM and clamp negative delay safely`() {
        val vttRaw = "\uFEFFWEBVTT\n\n00:00:01.000 --> 00:00:03.000\n<i>Intro</i> line\n"
        val cues = SubtitleConverter.parseToCues(vttRaw, "vtt")
        assertEquals(1, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals("Intro line", cues[0].text)

        val shifted = SubtitleConverter.cuesToWebVtt(cues, delayMs = -5000L)
        assertTrue(shifted.contains("00:00:00.000 --> 00:00:00.200"))
    }

    @Test
    fun `parse ASS and SSA dialogue strips styling tags and converts escapes`() {
        val ass = "\uFEFF[Events]\nDialogue: 0,0:00:02.50,0:00:05.00,Default,,0,0,0,,{\\b1}Bold{\\b0}\\hLine\\NSecond"
        val cues = SubtitleConverter.parseToCues(ass, "ass")
        assertEquals(1, cues.size)
        assertEquals(2500L, cues[0].startMs)
        assertEquals(5000L, cues[0].endMs)
        assertEquals("Bold Line\nSecond", cues[0].text)

        val ssaCues = SubtitleConverter.parseToCues(ass, "ssa")
        assertEquals(1, ssaCues.size)
    }

    @Test
    fun `parse SMI MPL SUB SubViewer and TXT formats`() {
        val smi = "<SAMI><BODY><SYNC Start=1500><P>Hi SAMI<SYNC Start=3500><P>&nbsp;</BODY></SAMI>"
        val smiCues = SubtitleConverter.parseToCues(smi, "smi")
        assertEquals(1, smiCues.size)
        assertEquals(1500L, smiCues[0].startMs)
        assertEquals("Hi SAMI", smiCues[0].text)

        val mpl = "[10][35]First|Line"
        val mplCues = SubtitleConverter.parseToCues(mpl, "mpl")
        assertEquals(1, mplCues.size)
        assertEquals(1000L, mplCues[0].startMs)
        assertEquals(3500L, mplCues[0].endMs)
        assertEquals("First\nLine", mplCues[0].text)

        val microDvd = "{25}{75}Frame text|Line2"
        val subCues = SubtitleConverter.parseToCues(microDvd, "sub")
        assertEquals(1, subCues.size)
        assertEquals(1000L, subCues[0].startMs)
        assertEquals(3000L, subCues[0].endMs)

        val subViewer = """
            [INFORMATION]
            [TITLE]Demo
            00:00:02.50,00:00:05.00
            Multi-line one
            Multi-line two

            00:00:06.00,00:00:08.00
            Third cue
        """.trimIndent()
        val svCues = SubtitleConverter.parseToCues(subViewer, "sub")
        assertEquals(2, svCues.size)
        assertEquals("Multi-line one\nMulti-line two", svCues[0].text)

        val tmTxt = "00:00:05:Timed line"
        val txtCues = SubtitleConverter.parseToCues(tmTxt, "txt")
        assertEquals(1, txtCues.size)
        assertEquals(5000L, txtCues[0].startMs)
        assertEquals("Timed line", txtCues[0].text)

        // MicroDVD stored inside .txt fallback
        val microTxtCues = SubtitleConverter.parseToCues(microDvd, "txt")
        assertEquals(1, microTxtCues.size)
    }

    @Test
    fun `unsupported idx format and plain prose txt yield no subtitle cues`() {
        assertFalse("idx" in SubtitleConverter.SUPPORTED_EXTENSIONS)
        assertTrue(SubtitleConverter.parseToCues("id: en, index: 0", "idx").isEmpty())
        assertTrue(SubtitleConverter.parseToCues("Just normal notes without timestamps.", "txt").isEmpty())
    }
}
