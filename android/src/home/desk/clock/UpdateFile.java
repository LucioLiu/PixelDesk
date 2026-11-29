package home.desk.clock;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class UpdateFile extends ContentProvider {
    public boolean onCreate(){return true;}
    private File apk(Uri uri){
        if(!"/update.apk".equals(uri.getPath()))throw new IllegalArgumentException();
        return new File(getContext().getCacheDir(),"update.apk");
    }
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(apk(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public String getType(Uri uri){apk(uri);return "application/vnd.android.package-archive";}
    public Cursor query(Uri uri,String[] columns,String selection,String[] args,String sort){
        File file=apk(uri);
        if(columns==null)columns=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(columns);
        MatrixCursor.RowBuilder row=c.newRow();
        for(String col:columns){
            if(OpenableColumns.SIZE.equals(col))row.add(file.length());
            else if(OpenableColumns.DISPLAY_NAME.equals(col))row.add("PixelDesk.apk");
            else row.add(null);
        }
        return c;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
