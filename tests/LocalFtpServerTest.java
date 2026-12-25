import com.tk.dosyoneticisi.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
class LocalFtpServerTest {
    static String send(BufferedWriter out,BufferedReader in,String cmd,int code)throws IOException{
        out.write(cmd+"\r\n");out.flush();String line=in.readLine();
        if(line==null||!line.startsWith(String.valueOf(code)))throw new AssertionError(cmd.split(" ")[0]+" expected "+code+", got "+line);
        return line;
    }
    static Socket data(BufferedWriter out,BufferedReader in,InetAddress address)throws IOException{
        String response=send(out,in,"EPSV",229);
        int port=Integer.parseInt(response.substring(response.indexOf("|||")+3,response.lastIndexOf("|")));
        Socket socket=new Socket(address,port);socket.setSoTimeout(5000);return socket;
    }
    public static void main(String[] args)throws Exception{
        Inet4Address addr=null;
        for(NetworkInterface ni:Collections.list(NetworkInterface.getNetworkInterfaces())){
            if(!ni.isUp()||ni.isLoopback())continue;
            for(InetAddress a:Collections.list(ni.getInetAddresses()))if(a instanceof Inet4Address){addr=(Inet4Address)a;break;}
            if(addr!=null)break;
        }
        if(addr==null){System.out.println("SKIP: FTP integration requires a local IPv4 interface");return;}
        File root=Files.createTempDirectory("tk-ftp-test").toFile();
        try{
            FileEngine e=new FileEngine(root);File share=e.mkdir(root,"share");
            Files.write(new File(share,"photo.jpg").toPath(),new byte[]{1,2,3});
            Files.write(new File(root,"private.txt").toPath(),new byte[]{9});
            try(LocalFtpServer server=new LocalFtpServer(e,share,addr,32,true,0);
                Socket client=new Socket(addr,server.port());
                BufferedReader in=new BufferedReader(new InputStreamReader(client.getInputStream(),StandardCharsets.UTF_8));
                BufferedWriter out=new BufferedWriter(new OutputStreamWriter(client.getOutputStream(),StandardCharsets.UTF_8))){
                client.setSoTimeout(5000);
                if(!in.readLine().startsWith("220"))throw new AssertionError("greeting");
                send(out,in,"PWD",530);send(out,in,"USER tk",331);send(out,in,"PASS wrong",530);send(out,in,"PASS "+server.password,230);
                send(out,in,"CWD ..",550);send(out,in,"RETR ../private.txt",550);
                try(Socket ds=data(out,in,addr)){
                    send(out,in,"RETR photo.jpg",150);if(!Arrays.equals(ds.getInputStream().readAllBytes(),new byte[]{1,2,3}))throw new AssertionError("download");
                }
                if(!in.readLine().startsWith("226"))throw new AssertionError("download complete");
                try(Socket ds=data(out,in,addr)){
                    send(out,in,"STOR incoming.bin",150);ds.getOutputStream().write(new byte[]{4,5});ds.shutdownOutput();
                }
                if(!in.readLine().startsWith("226"))throw new AssertionError("upload complete");
                send(out,in,"STOR photo.jpg",550);send(out,in,"DELE photo.jpg",502);send(out,in,"QUIT",221);
                if(!Arrays.equals(Files.readAllBytes(new File(share,"incoming.bin").toPath()),new byte[]{4,5}))throw new AssertionError("upload bytes");
            }
            System.out.println("PASS: FTP authentication, scoped access, passive download/upload, no overwrite/delete.");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}}
    }
}
