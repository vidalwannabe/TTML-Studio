// Roda no celular (pelo adb, sem abrir o app) o código de leitura de letras do APK: o Android usa o
// ICU para os padrões de texto (Regex), mais rígido que o Java do PC. Um padrão que o PC aceita e o
// Android recusa fecha o app (aconteceu na 3.45). Uso: tools/device-check/run.sh
import com.vidal.ttmldownloader.lyrics.*;
import com.vidal.ttmldownloader.scan.EmbeddedLyrics;
import java.util.List;

public class DevCheck {
    static int fail = 0;
    static void run(String name, Runnable r) {
        try { r.run(); System.out.println("ok   " + name); }
        catch (Throwable t) { fail++; System.out.println("FAIL " + name + ": " + t); Throwable c = t.getCause(); while (c != null) { System.out.println("     caused by " + c); c = c.getCause(); } }
    }
    static void init(String cls) { run("init " + cls, () -> { try { Class.forName(cls, true, DevCheck.class.getClassLoader()); } catch (ClassNotFoundException e) { throw new RuntimeException(e); } }); }
    public static void main(String[] a) {
        android.os.Looper.prepareMainLooper();
        String[] classes = {
            "com.vidal.ttmldownloader.info.TrackInfoReader", "com.vidal.ttmldownloader.lyrics.AppMark", "com.vidal.ttmldownloader.lyrics.Censor",
            "com.vidal.ttmldownloader.lyrics.LrcInfo", "com.vidal.ttmldownloader.lyrics.LyricsConvert", "com.vidal.ttmldownloader.lyrics.LyricsFormat",
            "com.vidal.ttmldownloader.lyrics.LyricsMerge", "com.vidal.ttmldownloader.lyrics.LyricsShift", "com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit",
            "com.vidal.ttmldownloader.lyrics.LyricsTimeline", "com.vidal.ttmldownloader.lyrics.LyricsText", "com.vidal.ttmldownloader.lyrics.TtmlInfo", "com.vidal.ttmldownloader.lyrics.TtmlPrep",
            "com.vidal.ttmldownloader.lyrics.TtmlStandard", "com.vidal.ttmldownloader.lyrics.Uncensor", "com.vidal.ttmldownloader.lyrics.UncensorLrc", "com.vidal.ttmldownloader.lyrics.WordLrc",
            "com.vidal.ttmldownloader.model.Track", "com.vidal.ttmldownloader.net.ItunesSearch", "com.vidal.ttmldownloader.net.Lrclib",
            "com.vidal.ttmldownloader.net.LrcRedSearch", "com.vidal.ttmldownloader.net.ZarzLyrics",
            "com.vidal.ttmldownloader.nowplaying.NowPlaying", "com.vidal.ttmldownloader.scan.EmbeddedLyrics", "com.vidal.ttmldownloader.scan.Tags",
        };
        for (String c : classes) init(c);
        String tt = "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" xmlns:ttp=\"http://www.w3.org/ns/ttml#parameter\" ttp:frameRate=\"30\"><head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/><ttm:agent type=\"group\" xml:id=\"v1000\"/></metadata></head><body><div><!-- c --><p begin='00:00:01:15' dur=\"2s\" ttm:agent=\"v1\"><span begin=\"1.5\" end=\"2\">Good</span> <span begin=\"2\" end=\"2.5\">morn</span><span begin=\"2.5\" end=\"3\">ing</span> <span ttm:role=\"x-bg\"><span begin=\"3\" end=\"3.4\">(oh)</span></span><br/>Caf&#233; <![CDATA[x]]></p><p begin=\"25f\" end=\"50f\" ttm:agent=\"v1000\">B<span ttm:role=\"x-translation\">T</span></p></div></body></tt>";
        run("TTML (prep + timeline)", () -> { List<LyricsTimeline.Line> l = LyricsTimeline.INSTANCE.parseText("a.ttml", tt); if (l.size() != 2) throw new RuntimeException("lines " + l.size()); });
        run("TTML unknown/info", () -> { LyricsFormat.INSTANCE.ttmlUnknown(tt); TtmlInfo.Companion.of(TtmlPrep.INSTANCE.prepare(tt)); });
        String lrc = "﻿[ar:x]\n[offset:+500]\n[00:10.00]v2:<00:10.00>Good <00:10.50>morn<00:11.00>ing<00:11.50>\n[bg: <00:11.00>(oh)]\n[00:12.00]\n[01:00:01.00]Late\n[Chorus]\n[00:20.00]Hi [00:20.50]there\n[00:20.00]Tr\n";
        run("LRC timeline", () -> LyricsTimeline.INSTANCE.parseText("a.lrc", lrc));
        run("LRC info/format/shift", () -> { LrcInfo.Companion.of(lrc); LyricsFormat.INSTANCE.lrcUnknown(lrc); LyricsShift.INSTANCE.shift("a.lrc", lrc, 500L); });
        run("SRT", () -> LyricsTimeline.INSTANCE.parseText("a.srt", "1\n00:00:01,000 --> 00:00:02,500\n<i>One</i> {\\an8}x\n"));
        run("VTT", () -> LyricsTimeline.INSTANCE.parseText("a.vtt", "WEBVTT\n\n00:01.000 --> 00:03.000\n<00:01.000>Hel<00:01.500>lo\n"));
        run("YRC", () -> LyricsTimeline.INSTANCE.parseText("a.yrc", "{\"t\":0}\n[1000,2000](1000,500,0)Hel(1500,500,0)lo\n"));
        run("TXT sniff", () -> LyricsTimeline.INSTANCE.parseText("a.txt", "plain\nlines"));
        run("decode", () -> LyricsText.INSTANCE.decode(new byte[]{(byte)0xFF,(byte)0xFE,'O',0,'i',0}));
        run("embedded", () -> EmbeddedLyrics.INSTANCE.read("a.mp3", new java.io.ByteArrayInputStream(new byte[]{'I','D','3',3,0,0,0,0,0,0})));
        run("shift ttml", () -> LyricsShift.INSTANCE.shift("a.ttml", TtmlPrep.INSTANCE.prepare(tt), 300L));
        run("voice edit ttml/lrc", () -> {
            java.util.Map<Integer, LyricsVoiceEdit.VoiceTag> ed = new java.util.HashMap<>();
            ed.put(0, LyricsVoiceEdit.VoiceTag.V2);
            LyricsVoiceEdit.INSTANCE.apply("a.ttml", TtmlPrep.INSTANCE.prepare(tt), ed);
            LyricsVoiceEdit.INSTANCE.apply("a.lrc", lrc, ed);
        });
        run("arquivo real do celular (Good Morning)", () -> {
            try {
                byte[] b = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("/sdcard/Music/Albums/Kanye West/Graduation/01 - Good Morning - Kanye West.ttml"));
                List<LyricsTimeline.Line> l = LyricsTimeline.INSTANCE.parse("x.ttml", b);
                int split = 0;
                for (LyricsTimeline.Line line : l) for (LyricsTimeline.Word w : line.getWords()) if (!w.getSpaceAfter()) split++;
                System.out.println("     linhas=" + l.size() + " silabas coladas=" + split);
            } catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
        System.out.println("RESULT fail=" + fail);
    }
}
