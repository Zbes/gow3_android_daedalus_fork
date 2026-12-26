package ro.cobrabm.fexdroid;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;
import com.gow3.android.R;
import com.gow3.android.data.SaveTimestamps;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Android font fallback for the save list. The game process alone owns the directory list. */
final class SaveListPanel {
    private final Context context;
    private final FrameLayout screen;
    private final PadBridge pad;
    private final File request, root;
    private final ExecutorService artwork=Executors.newSingleThreadExecutor();
    private LinearLayout panel;
    private ScrollView scroll;
    private View[] rows;
    private int selected, held, token;
    private boolean sent;
    private long lastStamp;
    private final Runnable closeMenu;

    SaveListPanel(Context context, FrameLayout screen, PadBridge pad, File base, Runnable closeMenu) {
        this.context=context;
        this.screen=screen;
        this.pad=pad;
        this.closeMenu=closeMenu;
        request=new File(base,"save-list.ui");
        root=new File(base,"user/savedata");
    }

    private int dp(int n) { return Math.round(n*context.getResources().getDisplayMetrics().density); }
    private TextView text(String value,int size,int color) {
        TextView view=new TextView(context);
        view.setTypeface(Typeface.DEFAULT);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setText(value);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private static String readText(DataInputStream in) throws IOException {
        int len=in.readInt();
        if (len<0 || len>1024) throw new IOException("Invalid save list item");
        byte[] bytes=new byte[len];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    boolean visible() { return panel!=null; }

    // Called by the existing IME poll. Snapshot data is written by atomic rename.
    void poll() {
        long stamp=request.lastModified();
        if (stamp==0) { dismiss(); return; }
        if (visible() && stamp==lastStamp) return;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(request)))) {
            if (in.readInt()!=0x534c3031) return;
            int id=in.readInt(), mode=in.readInt(), count=in.readInt();
            boolean hasNew=in.readInt()!=0;
            if (count<1 || count>33) return;
            String[] names=new String[count], images=new String[count];
            for (int i=0;i<count;i++) { names[i]=readText(in); images[i]=readText(in); }
            if (hasNew) names[0]=context.getString(R.string.save_pick_new);
            dismiss();
            token=id; lastStamp=stamp;
            present(mode,names,images,hasNew ? 1 : 0);
        } catch (IOException e) {
            android.util.Log.w("SaveList","Incomplete save list");
        }
    }

    private void present(int mode,String[] names,String[] images,int firstSave) {
        closeMenu.run();
        sent=false; selected=0; held=pad.saveButtons();
        panel=new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(ConsoleUi.panel(context));
        panel.setPadding(dp(12),dp(8),dp(12),dp(8));
        panel.setClickable(true);
        panel.setElevation(dp(16));
        LinearLayout header=new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text(context.getString(mode==1 ? R.string.save_pick_save :
            mode==2 ? R.string.save_pick_load : R.string.save_pick_delete),20,Color.WHITE);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1f));
        TextView back=text(context.getString(R.string.deck_back),15,0xff8de6ff);
        back.setBackground(ConsoleUi.focus(context,false));
        back.setPadding(dp(14),dp(10),dp(14),dp(10));
        back.setOnClickListener(v->answer(-2));
        header.addView(back);
        panel.addView(header,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams accent=new LinearLayout.LayoutParams(-1,dp(1));
        accent.setMargins(0,dp(7),0,dp(9));
        panel.addView(ConsoleUi.rule(context),accent);
        scroll=new ScrollView(context);
        LinearLayout list=new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        rows=new View[names.length];
        TextView[] dates=new TextView[names.length];
        for(int n=0;n<names.length;n++) {
            final int index=n;
            LinearLayout row=new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(9),dp(6),dp(9),dp(6));
            ImageView picture=new ImageView(context);
            picture.setBackgroundColor(0x88001133);
            picture.setImageResource(R.drawable.dash_files);
            picture.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            row.addView(picture,dp(98),dp(56));
            if (!images[n].isEmpty()) loadIcon(images[n],picture,panel);
            LinearLayout lines=new LinearLayout(context);
            lines.setOrientation(LinearLayout.VERTICAL);
            lines.setPadding(dp(12),0,0,0);
            String[] parts=names[n].split("\n",3);
            for(int i=0;i<parts.length;i++) {
                if(parts[i].isEmpty()) continue;
                TextView line=text(parts[i],i==0?16:12,i==0?Color.WHITE:0xffc7e5ff);
                if(i==1) dates[n]=line;
                lines.addView(line);
            }
            row.addView(lines,new LinearLayout.LayoutParams(0,-2,1f));
            row.setOnClickListener(v->{ if (selected==index) answer(index); else highlight(index); });
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.bottomMargin=dp(3); list.addView(row,lp); rows[n]=row;
        }
        if (names.length > firstSave) {
            final View owner=panel;
            artwork.execute(()->{
                android.content.SharedPreferences prefs=context.getSharedPreferences("gow3",Context.MODE_PRIVATE);
                String[] labels=SaveTimestamps.resolve(request.getParentFile(),prefs.getString("update_dir",null),
                    prefs.getString("game_dir",null),names,images,firstSave);
                screen.post(()->{
                    if(panel!=owner) return;
                    for(int i=firstSave;i<labels.length;i++)
                        if(dates[i]!=null && labels[i]!=null) dates[i].setText(labels[i]);
                });
            });
        }
        scroll.addView(list);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        TextView footer=text(context.getString(R.string.save_pick_hint),12,0xffb5dfff);
        footer.setPadding(dp(4),dp(8),0,0);
        panel.addView(footer);
        int w=screen.getWidth(),h=screen.getHeight();
        screen.addView(panel,new FrameLayout.LayoutParams(w>0?Math.round(.76f*w):-1,h>0?Math.round(.88f*h):-1,Gravity.CENTER));
        pad.setSavePicker(this::input);
        highlight(0);
    }

    private void loadIcon(String path,ImageView target,View owner) {
        artwork.execute(()->{
            try {
                File candidate=new File(path);
                File image=(candidate.isAbsolute() ? candidate : new File(request.getParentFile(),path)).getCanonicalFile();
                if (!image.getPath().startsWith(root.getCanonicalPath()+File.separator)
                    || !image.getName().matches("(?i)(icon0|preview|thumbnail)\\.png")
                    || image.length()>8*1024*1024) return;
                BitmapFactory.Options o=new BitmapFactory.Options();
                o.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(image.getPath(),o);
                if(o.outWidth<1 || o.outHeight<1 || o.outWidth>8192 || o.outHeight>8192) return;
                o.inJustDecodeBounds=false;
                o.inSampleSize=1;
                while(o.outWidth/o.inSampleSize>480 || o.outHeight/o.inSampleSize>270) o.inSampleSize*=2;
                Bitmap icon=BitmapFactory.decodeFile(image.getPath(),o);
                if(icon!=null) screen.post(()->{
                    if(panel==owner) {
                        target.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        target.setImageBitmap(icon);
                    }
                });
            } catch (IOException | RuntimeException ignored) {}
        });
    }

    private void highlight(int next) {
        selected=(next+rows.length)%rows.length;
        for (int i=0;i<rows.length;i++) rows[i].setBackground(ConsoleUi.row(context,i==selected));
        View row=rows[selected];
        row.post(()-> row.requestRectangleOnScreen(new android.graphics.Rect(0,0,row.getWidth(),row.getHeight()),true));
    }

    private void input(int state) {
        int edge=state & ~held; held=state;
        if(!visible() || sent) return;
        if((edge&8)!=0) answer(-2);
        else if((edge&1)!=0) highlight(selected-1);
        else if((edge&2)!=0) highlight(selected+1);
        else if((edge&4)!=0) answer(selected);
    }

    boolean key(KeyEvent event) {
        if (!visible()) return false;
        int key=event.getKeyCode();
        if (key!=KeyEvent.KEYCODE_ENTER && key!=KeyEvent.KEYCODE_DPAD_CENTER &&
            key!=KeyEvent.KEYCODE_ESCAPE) return false;
        if(event.getAction()==KeyEvent.ACTION_UP) answer(key==KeyEvent.KEYCODE_ESCAPE?-2:selected);
        return true;
    }
    void cancel() { if(visible()) answer(-2); }

    private void answer(int choice) {
        if(sent || !visible()) return;
        File temp=new File(request.getPath()+".part"), reply=new File(request.getPath()+".reply");
        try {
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(temp))) {
                out.writeInt(token); out.writeInt(choice);
            }
            if(!temp.renameTo(reply)) throw new IOException("Cannot return selection");
            sent=true;
        } catch(IOException e) { temp.delete(); android.util.Log.w("SaveList","Could not return index"); }
    }

    private void dismiss() {
        if(panel==null) return;
        screen.removeView(panel);
        panel=null; rows=null; scroll=null;
        pad.setSavePicker(null);
    }

    void release() { dismiss(); artwork.shutdownNow(); }
}
