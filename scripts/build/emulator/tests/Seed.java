import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.swig.settings_pack;
import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** Shares a folder with the emulator, for torrents.sh: Seed FOLDER PORT OUT.torrent. Prints a magnet link that says where to find it. Ends when its input does. */
public final class Seed {
    public static void main(String[] a) throws Exception {
        File folder = new File(a[0]);
        TorrentBuilder.Result r = new TorrentBuilder().path(folder).generate();
        byte[] b = r.entry().bencode();
        Files.write(new File(a[2]).toPath(), b);
        TorrentInfo t = TorrentInfo.bdecode(b);
        SessionManager s = new SessionManager();
        SettingsPack p = new SettingsPack();
        p.listenInterfaces("0.0.0.0:" + a[1]);
        p.setEnableDht(false);
        p.setEnableLsd(false);
        p.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false);
        p.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false);
        p.uploadRateLimit(a.length > 3 ? Integer.parseInt(a[3]) * 1024 : 0);
        p.setBoolean(settings_pack.bool_types.rate_limit_ip_overhead.swigValue(), false);
        s.start(new SessionParams(p));
        s.download(t, folder.getAbsoluteFile().getParentFile());
        for (int i = 0; i < 100; i++) { TorrentHandle[] h = s.getTorrentHandles(); if (h != null && h.length > 0 && h[0].status().isSeeding()) break; Thread.sleep(100); }
        System.out.println("magnet:?xt=urn:btih:" + t.infoHashes().getBest().toHex() + "&dn=Test&x.pe=127.0.0.1:" + a[1]);
        System.out.flush();
        while (System.in.read() >= 0) { }
        s.stop();
        System.exit(0);
    }
}
