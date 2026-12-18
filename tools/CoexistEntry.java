// Run with the NPatch build-876 JAR on the JDK 21 classpath. Build-time only.
import java.io.File;
import java.io.IOException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import pxb.android.axml.AxmlParser;
import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;
import top.nkbe.nza.sign.GenericSignatureKey;
import top.nkbe.nza.sign.V2V3SchemeSigner;
import top.nkbe.nza.zip.ZipFile;
import top.nkbe.nza.zip.ZipMaker;

/**
 * Rebuilds an entry-hook NPatch archive for the selected package. The host manifest keeps its
 * original appComponentFactory name; NPatch's classes2.dex supplies the shadowing shim. The
 * supplied host (official or trimmed) is linked as assets/npatch/origin.apk.
 */
public final class CoexistEntry {
    private static final String ORIGINAL = "com.netease.cloudmusic";
    private static final String TARGET = "com.redstar.redefinencm.music";
    private static final String MANIFEST = "AndroidManifest.xml";
    private static final String ORIGIN = "assets/npatch/origin.apk";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Set<String> PERMISSION_TAGS = Set.of("permission", "uses-permission", "uses-permission-sdk-23");
    private static final Set<String> GUARDS = Set.of("permission", "readPermission", "writePermission");

    // Only permissions defined by this app belong to it. Platform or OEM permissions that merely
    // share a prefix are not renamed.
    private static Map<String, String> declarations(byte[] xml) throws IOException {
        var names = new HashMap<String, String>();
        var p = new AxmlParser(xml);
        for (int e; (e = p.next()) != AxmlParser.END_FILE;) {
            if (e != AxmlParser.START_TAG || !"permission".equals(p.getName())) continue;
            for (int i = 0; i < p.getAttrCount(); i++) {
                if (!"name".equals(p.getAttrName(i))) continue;
                String name = (String) p.getAttrValue(i);
                String mapped = name.equals("com.netease.permission.REQUEST_OPEN_API")
                        ? TARGET + ".permission.REQUEST_OPEN_API" : name.replace(ORIGINAL, TARGET);
                if (name.equals(mapped) || names.put(name, mapped) != null) {
                    throw new IOException("Unrecognized or duplicate permission: " + name);
                }
            }
        }
        if (names.size() != 7) throw new IOException("Unexpected 9.6.43 permission count");
        return names;
    }

    private static NodeVisitor visit(NodeVisitor writer, String tag, Map<String, String> names, boolean coexist) {
        return new NodeVisitor(writer) {
            @Override public NodeVisitor child(String ns, String name) {
                return visit(super.child(ns, name), name, names, coexist);
            }

            @Override public void attr(String ns, String name, int id, int type, Object value) {
                if (ANDROID.equals(ns)) {
                    if (coexist && value instanceof String text) {
                        if (GUARDS.contains(name) || ("name".equals(name) && PERMISSION_TAGS.contains(tag))) {
                            value = names.getOrDefault(text, text);
                        } else if ("taskAffinity".equals(name) && !text.isEmpty() && !text.startsWith(":")) {
                            value = text.contains(ORIGINAL) ? text.replace(ORIGINAL, TARGET) : TARGET + "." + text;
                        }
                    }
                    // Icon aliases targeting MainActivity override the application label.
                    if (tag.equals("activity-alias") && name.equals("label") && type == TYPE_REFERENCE
                            && Integer.valueOf(0x7f130373).equals(value)) {
                        type = TYPE_STRING;
                        value = "RedefineNCM";
                    }
                }
                super.attr(ns, name, id, type, value);
            }
        };
    }

    private static byte[] manifest(byte[] xml, boolean coexist) throws IOException {
        var names = coexist ? declarations(xml) : Map.<String, String>of();
        var writer = new AxmlWriter();
        new AxmlReader(xml).accept(new AxmlVisitor(writer) {
            @Override public NodeVisitor child(String ns, String name) {
                return visit(super.child(ns, name), name, names, coexist);
            }
        });
        return writer.toByteArray();
    }

    private static void assemble(File client, File staged, File result, byte[] trimmedManifest,
                                 boolean coexist) throws IOException {
        // Recreate NPatch's linked archive with its own writer: ordinary ZIP repacking would
        // expand or invalidate the virtual resources pointing into the byte-exact original.
        try (var source = new ZipFile(client); var patch = new ZipFile(staged); var out = new ZipMaker(result)) {
            try (var in = patch.getInputStream(patch.getEntryNonNull(MANIFEST))) {
                out.putNextEntry(MANIFEST);
                out.write(manifest(trimmedManifest == null ? in.readAllBytes() : trimmedManifest, coexist));
                out.closeEntry();
            }
            for (String name : new String[]{
                    "assets/npatch/config.json",
                    "assets/npatch/loader.bin",
                    "classes.dex",
                    "classes2.dex",
                    "assets/npatch/so/arm64-v8a/libnpatch.so",
                    "assets/npatch/so/x86_64/libnpatch.so",
                    "assets/npatch/modules/com.redstar.redefinencm.apk"}) {
                var entry = patch.getEntryNonNull(name);
                out.setMethod(entry.getMethod());
                out.putNextEntry(name);
                try (var in = patch.getInputStream(entry)) { out.writeFully(in); }
                out.closeEntry();
            }
            // Entry-hook mode keeps the original classes out of the outer archive. NPatch loads
            // them from the host linked at assets/npatch/origin.apk.
            var original = out.putNextHostEntry(ORIGIN, source);
            for (var entry : source.getEntries()) {
                String name = entry.getName();
                if (name.equals(MANIFEST) || name.matches("classes[0-9]*\\.dex")) continue;
                original.putNextVirtualEntry(name);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 6 && args.length != 7) {
            throw new IllegalArgumentException("Expected host, stage, result, keystore, alias, package and optional manifest");
        }
        File result = new File(args[2]);
        if (result.exists()) throw new IOException("Output must be new");
        String packageName = args[5];
        if (!TARGET.equals(packageName) && !ORIGINAL.equals(packageName)) {
            throw new IllegalArgumentException("Unsupported package: " + packageName);
        }
        assemble(new File(args[0]), new File(args[1]), result,
            args.length == 7 ? java.nio.file.Files.readAllBytes(java.nio.file.Path.of(args[6])) : null,
            TARGET.equals(packageName));
        char[] password = System.getenv("RNCM_STORE_PASS").toCharArray();
        try {
            var keyStore = KeyStore.getInstance(new File(args[3]), password);
            var key = (PrivateKey) keyStore.getKey(args[4], password);
            var certificate = (X509Certificate) keyStore.getCertificate(args[4]);
            V2V3SchemeSigner.sign(result, new GenericSignatureKey(key, certificate), true, true);
        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
