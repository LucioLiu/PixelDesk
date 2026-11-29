package home.desk.clock;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Locale;

final class Updates {
    private static final String REPO="https://github.com/LucioLiu/PixelDesk/releases/download/";
    private static final String API="https://api.github.com/repos/LucioLiu/PixelDesk/releases/latest";
    private static final long INTERVAL=12*60*60*1000L;
    private static final int LIMIT=32*1024*1024;
    private final Panel p;
    private final SharedPreferences prefs;
    private final String installed;
    private boolean checking,manual,downloading,visible;
    private String latest="",url="",digest="";

    Updates(Panel panel){
        p=panel;
        prefs=p.getSharedPreferences("updates",0);
        try{installed=p.getPackageManager().getPackageInfo(p.getPackageName(),0).versionName;}
        catch(Exception e){throw new IllegalStateException(e);}
        latest=prefs.getString("version","");
        url=prefs.getString("url","");
        digest=prefs.getString("digest","");
    }
    private String tr(String zh,String en){return p.lang(zh,en);}
    private void toast(String text){Toast.makeText(p,text,Toast.LENGTH_LONG).show();}
    String label(){return tr("检查更新","Check for updates")+"  ·  "+installed+
            (available()?"  →  "+latest:"");}
    boolean available(){return newer(latest,installed);}
    static boolean newer(String candidate,String current){
        if(!candidate.matches("[0-9]{1,8}(\\.[0-9]{1,8}){0,2}")||
           !current.matches("[0-9]{1,8}(\\.[0-9]{1,8}){0,2}"))return false;
        String[] a=candidate.split("\\."),b=current.split("\\.");
        for(int i=0;i<Math.max(a.length,b.length);i++){
            int x=i<a.length?Integer.parseInt(a[i]):0,y=i<b.length?Integer.parseInt(b[i]):0;
            if(x!=y)return x>y;
        }
        return false;
    }
    void start(){visible=true;auto.run();}
    void stop(){visible=false;p.main.removeCallbacks(auto);}
    private final Runnable auto=new Runnable(){public void run(){
        long elapsed=System.currentTimeMillis()-prefs.getLong("checked",0);
        if(elapsed<0||elapsed>=INTERVAL)check(false);
        p.main.postDelayed(this,60*60*1000L);
    }};
    private static HttpURLConnection open(String address) throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(10000);c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent","PixelDesk-Android");
        return c;
    }
    void check(boolean tapped){
        manual|=tapped;
        if(tapped)toast(tr("正在检查更新…","Checking for updates…"));
        if(checking)return;
        checking=true;
        p.workers.execute(()->{
            try{
                HttpURLConnection c=open(API);
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){copy(in,bytes,1024*1024);}
                finally{c.disconnect();}
                JSONObject release=new JSONObject(bytes.toString("UTF-8"));
                String tag=release.getString("tag_name");
                if(!tag.matches("v[0-9]{1,8}(\\.[0-9]{1,8}){1,2}")||release.getBoolean("prerelease")||release.getBoolean("draft"))throw new IOException();
                String link=REPO+tag+"/PixelDesk.apk",hash=null;
                JSONArray assets=release.getJSONArray("assets");
                for(int i=0;i<assets.length();i++){
                    JSONObject a=assets.getJSONObject(i);
                    if(link.equals(a.optString("browser_download_url")))hash=a.optString("digest");
                }
                if(hash==null||!hash.matches("sha256:[0-9a-f]{64}"))throw new IOException();
                final String verified=hash.substring(7);
                p.main.post(()->{
                    if(p.isDestroyed())return;
                    latest=tag.substring(1);url=link;digest=verified;
                    prefs.edit().putString("version",latest).putString("url",url).putString("digest",digest)
                        .putLong("checked",System.currentTimeMillis()).apply();
                    checking=false;p.updateBadge();
                    if(visible&&manual){if(available())offer();else toast(tr("已是最新版本 ","Up to date · ")+installed);}
                    manual=false;
                });
            }catch(Exception e){p.main.post(()->{
                checking=false;
                if(manual&&visible){if(available())offer();else toast(tr("无法连接 GitHub，请稍后重试","Cannot reach GitHub. Try again later."));}
                manual=false;
            });}
        });
    }
    private void offer(){
        new AlertDialog.Builder(p).setTitle("PixelDesk "+latest)
            .setMessage(tr("当前版本 ","Installed version ")+installed)
            .setNegativeButton(tr("稍后","Later"),null)
            .setPositiveButton(tr("下载并安装","Download and install"),(d,w)->download()).show();
    }
    private static void copy(InputStream in,OutputStream out,int limit)throws IOException{
        byte[] buf=new byte[16384];int n,total=0;
        while((n=in.read(buf))!=-1){total+=n;if(total>limit)throw new IOException();out.write(buf,0,n);}
    }
    private void download(){
        if(downloading)return;
        final String version=latest,address=url,expected=digest;
        downloading=true;toast(tr("正在准备安装包…","Preparing update…"));
        p.workers.execute(()->{
            File temp=null;
            try{
                temp=File.createTempFile("update-",".apk",p.getCacheDir());
                MessageDigest sha=MessageDigest.getInstance("SHA-256");
                HttpURLConnection c=open(address);
                try(InputStream in=new java.security.DigestInputStream(c.getInputStream(),sha);OutputStream out=new FileOutputStream(temp)){
                    copy(in,out,LIMIT);
                }finally{c.disconnect();}
                StringBuilder hex=new StringBuilder();
                for(byte b:sha.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
                PackageInfo info=p.getPackageManager().getPackageArchiveInfo(temp.getPath(),0);
                if(!expected.contentEquals(hex)||info==null||!p.getPackageName().equals(info.packageName)||
                    !version.equals(info.versionName)||info.getLongVersionCode()<=p.getPackageManager().getPackageInfo(p.getPackageName(),0).getLongVersionCode())
                    throw new IOException();
                File file=new File(p.getCacheDir(),"update.apk");
                java.nio.file.Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                p.main.post(()->{downloading=false;if(visible)install();});
            }catch(Exception e){p.main.post(()->{downloading=false;if(visible)toast(tr("更新包下载或校验失败，请重试","Download or verification failed. Please retry."));});}
            finally{if(temp!=null)temp.delete();}
        });
    }
    void install(){
        try{
            if(!p.getPackageManager().canRequestPackageInstalls()){
                p.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+p.getPackageName())),701);
                return;
            }
            Uri uri=Uri.parse("content://"+p.getPackageName()+".updates/update.apk");
            p.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(Exception e){toast(tr("无法打开系统安装器","Cannot open the system installer"));}
    }
}
