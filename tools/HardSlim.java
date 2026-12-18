import java.io.*;
import java.util.*;
import java.util.zip.*;
import top.nkbe.nza.zip.ZipMaker;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.reference.TypeReference;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.iface.reference.FieldReference;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import pxb.android.axml.*;

/** Only for the pinned 9.6.43 host. Never touch shared playback libraries or resource IDs. */
public final class HardSlim {
    static final String HOST = "com.netease.cloudmusic.";
    static final List<String> TREES = List.of("music.biz.mlog.", "music.biz.mlogproduct.",
        "music.biz.mlogdetail.", "music.biz.web.handler.", "music.biz.web.webcontainer.",
        "module.webview.audio.", "module.ad.motivation.", "module.ad.banner.download.",
        "module.ad.ui.", "module.ad.boot.ui.", "ui.ad.dslview.");
    static final Set<String> CLASSES = Set.of("ui.NeteaseMusicWebView", "core.webview.ui.LollipopFixedWebView",
        "module.webview.BrowserPreService", "activity.AdActionClientInfoActivity", "activity.LoadingAdActivity",
        "activity.MLogAggregationMusicActivity", "activity.MainProcessAdEmbedBrowserActivity",
        "activity.MainWebContainerActivity", "activity.StudyRoomMainWebActivity", "activity.MainProcessWebActivity",
        "activity.KtvRoomBrowserActivity", "activity.ThemeColorTopBarBrowserActivity", "activity.EmbedBrowserActivity",
        "activity.BP_EmbedBrowserActivity", "activity.MainProcessEmbedBrowserActivity", "activity.TransparentBrowserActivity",
        "activity.TransparentMakePicBrowserActivity");
    static boolean remove(String name) {
        if (name.startsWith("com.netease.play.webview.")) return true;
        if (!name.startsWith(HOST)) return false;
        String local = name.substring(HOST.length());
        for (String prefix : TREES) if (local.startsWith(prefix)) return true;
        int end = local.indexOf('$');
        return CLASSES.contains(end < 0 ? local : local.substring(0, end));
    }
    static boolean asset(String name) {
        return name.startsWith("assets/mlog") || name.startsWith("assets/rn_rn-ad-free-music@index/") ||
            name.startsWith("assets/ad_") || name.startsWith("assets/nmcvideopublish/") ||
            name.startsWith("assets/videorecord/") || name.startsWith("assets/video_icn_watermark_");
    }
    static int components, classes, assets;
    // Shared routers and data binding register every feature eagerly. A missing class literal
    // aborts the entire registry, including unrelated RN services needed by cold start.
    static final Set<String> registered = new HashSet<>();
    static final Map<String, Set<String>> edges = new HashMap<>();
    static void scan(byte[] data) {
        for (var c : new DexBackedDexFile(null, data).getClasses()) {
            if (c.getSuperclass() != null) registered.add(c.getSuperclass());
            registered.addAll(c.getInterfaces());
            var required = remove(name(c.getType())) ? edges.computeIfAbsent(c.getType(), k -> new HashSet<>()) : registered;
            for (var m : c.getMethods()) {
                var impl = m.getImplementation();
                if (impl == null) continue;
                for (var ins : impl.getInstructions()) {
                    if (!(ins instanceof ReferenceInstruction ref)) continue;
                    String type = switch (ref.getReference()) {
                        case TypeReference t -> t.getType();
                        case FieldReference f -> f.getDefiningClass();
                        case MethodReference call -> call.getDefiningClass();
                        default -> "";
                    };
                    if (type.startsWith("Lcom/netease/") && remove(name(type))) required.add(type);
                }
            }
        }
    }
    static byte[] manifest(byte[] data) throws IOException {
        var xml = new Axml();
        new AxmlReader(data).accept(xml);
        for (var app : xml.firsts.getFirst().children) {
            if (!app.name.equals("application")) continue;
            int before = app.children.size();
            app.children.removeIf(node -> Set.of("activity", "activity-alias", "service", "receiver").contains(node.name)
                && node.attrs.stream().anyMatch(a -> (a.name.equals("name") || a.name.equals("targetActivity"))
                    && a.value instanceof String s && remove(s)));
            components += before - app.children.size();
        }
        var writer = new AxmlWriter();
        xml.accept(writer);
        return writer.toByteArray();
    }
    static String name(String type) { return type.substring(1, type.length()-1).replace('/', '.'); }
    static byte[] dex(byte[] data) throws IOException {
        var file = new DexBackedDexFile(null, data);
        var kept = new ArrayList<>(file.getClasses());
        if (!kept.removeIf(c -> remove(name(c.getType())) && !registered.contains(c.getType()))) return data;
        classes += file.getClasses().size() - kept.size();
        var pool = new DexPool(file.getOpcodes());
        kept.forEach(pool::internClass);
        var store = new MemoryDataStore();
        pool.writeTo(store);
        return store.getData();
    }
    public static void main(String[] args) throws Exception {
        try (var src = new top.nkbe.nza.zip.ZipFile(new File(args[0])); var out = new ZipMaker(args[1])) {
            for (var entry : src.getEntries()) {
                if (entry.getName().matches("classes[0-9]*\\.dex")) try (var in = src.getInputStream(entry)) { scan(in.readAllBytes()); }
            }
            var queue = new ArrayDeque<>(registered);
            while (!queue.isEmpty()) for (String next : edges.getOrDefault(queue.remove(), Set.of())) {
                if (registered.add(next)) queue.add(next);
            }
            out.setLevel(9);
            for (var entry : src.getEntries()) {
                String n = entry.getName();
                if (asset(n)) { assets++; continue; }
                if (n.matches("META-INF/[^/]+\\.(SF|RSA|DSA|EC|MF)")) continue;
                boolean dex = n.matches("classes[0-9]*\\.dex"), xml = n.equals("AndroidManifest.xml");
                if (!dex && !xml) { out.copyZipEntry(entry, src); continue; }
                out.setMethod(ZipEntry.DEFLATED);
                out.putNextEntry(n);
                try (var in = src.getInputStream(entry)) {
                    if (xml) out.write(manifest(in.readAllBytes()));
                    else out.write(dex(in.readAllBytes()));
                }
                out.closeEntry();
            }
        }
        if (components < 40 || classes < 1 || assets < 10) throw new IOException("Incomplete trim");
        System.out.printf("Removed %d classes, %d components, %d assets%n", classes, components, assets);
        try (var stage = new ZipFile(args[2]); var in = stage.getInputStream(stage.getEntry("AndroidManifest.xml"))) {
            java.nio.file.Files.write(java.nio.file.Path.of(args[3]), manifest(in.readAllBytes()));
        }
    }
}
