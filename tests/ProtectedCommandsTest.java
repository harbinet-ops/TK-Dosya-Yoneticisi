import com.tk.dosyoneticisi.ProtectedCommands;
import java.io.*;
import java.util.Arrays;

class ProtectedCommandsTest {
    interface Checked { void run() throws Exception; }
    static void denied(Checked c) throws Exception {
        try {c.run();} catch(IOException expected){return;}
        throw new AssertionError("Unsafe operation accepted");
    }
    public static void main(String[] args) throws Exception {
        String root="/storage/emulated/0";
        String base=root+"/Android/obb";
        String valid=ProtectedCommands.command("list",root,base,"");
        if(!valid.contains("TK_OK"))throw new AssertionError("Missing success marker");
        denied(()->ProtectedCommands.command("list",root,"/data/user/0",""));
        denied(()->ProtectedCommands.command("list",root,base+"/../../Download",""));
        denied(()->ProtectedCommands.command("delete",root,base+"/game.obb",""));
        denied(()->ProtectedCommands.command("export",root,base+"/game.obb",root+"/Download/sub/file"));
        denied(()->ProtectedCommands.command("import",root,base+"/game.obb","/data/local/tmp/payload"));
        String quoted=ProtectedCommands.command("list",root,base+"/a'b;$(id)","");
        if(!quoted.contains("'\"'\"'"))throw new AssertionError("Path must be shell quoted");
        String copy=ProtectedCommands.command("export",root,base+"/game.obb",root+"/Download/game.obb");
        if(!copy.contains("cmp -s")||!copy.contains("mv -n"))throw new AssertionError("Copy requires verification and no overwrite");
        denied(()->ProtectedCommands.collect(new ByteArrayInputStream(new byte[ProtectedCommands.LIMIT+1])));
        System.out.println("PASS: protected-path validation, command allowlist, shell escaping, copy checks, output bound.");
    }
}
