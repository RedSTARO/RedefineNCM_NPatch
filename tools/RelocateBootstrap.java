// Build-time only. Repackage NPatch 857's default-package helpers, never the client.
import java.io.BufferedInputStream;
import java.util.zip.ZipFile;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.rewriter.DexRewriter;
import org.jf.dexlib2.rewriter.Rewriter;
import org.jf.dexlib2.rewriter.RewriterModule;
import org.jf.dexlib2.rewriter.Rewriters;
import org.jf.dexlib2.rewriter.TypeRewriter;
import org.jf.dexlib2.writer.pool.DexPool;

public final class RelocateBootstrap {
    public static void main(String[] args) throws Exception {
        var rewriter = new DexRewriter(new RewriterModule() {
            @Override public Rewriter<String> getTypeRewriter(Rewriters rewriters) {
                return new TypeRewriter() {
                    @Override protected String rewriteUnwrappedType(String type) {
                        return type.matches("L[a-i];")
                                ? "Lcom/redstar/redefinencm/bootstrap/" + type.substring(1) : type;
                    }
                };
            }
        });
        try (var cli = new ZipFile(args[0]);
             var input = new BufferedInputStream(cli.getInputStream(cli.getEntry("assets/npatch/metaloader.dex")))) {
            var dex = DexBackedDexFile.fromInputStream(Opcodes.forApi(28), input);
            DexPool.writeTo(args[1], rewriter.getDexFileRewriter().rewrite(dex));
        }
    }
}
