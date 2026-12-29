package com.chordworld.g3n;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.app.PendingIntent;
import android.content.*;
import android.hardware.usb.*;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private final int bg = Color.rgb(10,14,22), panel = Color.rgb(20,28,40);
    private final int green = Color.rgb(91,245,176), blue = Color.rgb(75,177,255);
    private LinearLayout body;
    private SharedPreferences prefs;
    private JSONArray songs;
    private int transpose = 0, bank = 1, selectedPatch = 1, bpm = 120;
    private int pedalMode = 0, selectedSlot = 0;
    private String chordWebUrl = "";
    private boolean favoritesOnly = false;
    private long lastTapTime = 0;
    private final boolean[] stompOn = {false,false,false};
    private JSONObject activeSong;
    private boolean liveScreen = false;
    private boolean songsScreen = false;
    private String onlineSearchText = "";
    private String onlineSearchStatus = "Search once for song lyrics and guitar chord charts.";
    private boolean onlineSearching = false;
    private JSONArray onlineResults = new JSONArray();
    private String onlinePreviewText = "";
    private String onlineSearchTitle = "";
    private String onlineSearchArtist = "";
    private String onlineLyricsText = "";
    private String onlineChordText = "";
    private UsbManager usbManager;
    private UsbDeviceConnection usbConnection;
    private UsbInterface usbMidiInterface;
    private UsbEndpoint usbMidiIn, usbMidiOut;
    private boolean pedalHandshakeRunning = false;
    private boolean tunerVisible = false;
    private volatile boolean tunerRunning = false;
    private Thread tunerThread;
    private TextView tunerNoteView, tunerFreqView, tunerCentsView;
    private final Handler tunerHandler = new Handler(Looper.getMainLooper());
    private String usbStatus = "USB MIDI SCANNING";
    private String usbDeviceLabel = "";
    private static final String USB_PERMISSION = "com.chordworld.g3n.USB_PERMISSION";
    private BroadcastReceiver usbReceiver;
    private int pedalPatchCount=0, pedalPatchSize=0, pedalBankSize=0, pedalCurrentPatch=0;
    private int midiBank=0, midiProgram=-1;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("chordworld", MODE_PRIVATE);
        bank = prefs.getInt("bank", 1);
        loadSongs();
        usbManager = (UsbManager)getSystemService(USB_SERVICE);
        registerUsbReceiver();
        scanUsb();
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        showLive();
    }

    private void registerUsbReceiver() {
        usbReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (USB_PERMISSION.equals(action)) {
                    UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                    if (granted && device != null) openUsbMidi(device);
                    else { usbStatus = "USB PERMISSION DENIED"; usbDeviceLabel = ""; }
                } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                    scanUsb();
                } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                    UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    if (device != null && usbConnection != null) closeUsbMidi();
                    usbStatus = "USB DEVICE DISCONNECTED"; usbDeviceLabel = "";
                    if (body != null) refreshCurrentScreen();
                }
            }
        };
        IntentFilter filter = new IntentFilter(USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbReceiver, filter);
    }
    private boolean isMidiDevice(UsbDevice device) {
        for (int i=0;i<device.getInterfaceCount();i++) {
            UsbInterface intf=device.getInterface(i);
            if (intf.getInterfaceClass()==UsbConstants.USB_CLASS_AUDIO &&
                intf.getInterfaceSubclass()==3) return true;
        }
        return false;
    }
    private void scanUsb() {
        if (usbManager == null) return;
        java.util.HashMap<String,UsbDevice> devices=usbManager.getDeviceList();
        if (devices.isEmpty()) {
            usbStatus="NO USB DEVICE — CHECK OTG";
            usbDeviceLabel="";
            return;
        }
        for (UsbDevice device:devices.values()) {
            if (!isMidiDevice(device)) continue;
            if (usbManager.hasPermission(device)) openUsbMidi(device);
            else {
                usbStatus="ZOOM MIDI DEVICE FOUND — REQUESTING PERMISSION";
                PendingIntent pi=PendingIntent.getBroadcast(this,0,new Intent(USB_PERMISSION).setPackage(getPackageName()),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                usbManager.requestPermission(device,pi);
            }
            return;
        }
        usbStatus="USB DEVICE FOUND — NO MIDI STREAMING INTERFACE";
        usbDeviceLabel="";
    }
    private void openUsbMidi(UsbDevice device) {
        closeUsbMidi();
        for (int i=0;i<device.getInterfaceCount();i++) {
            UsbInterface intf=device.getInterface(i);
            if (!(intf.getInterfaceClass()==UsbConstants.USB_CLASS_AUDIO && intf.getInterfaceSubclass()==3)) continue;
            UsbEndpoint in=null,out=null;
            for (int e=0;e<intf.getEndpointCount();e++) {
                UsbEndpoint ep=intf.getEndpoint(e);
                if (ep.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.getDirection()==UsbConstants.USB_DIR_IN) in=ep;
                    if (ep.getDirection()==UsbConstants.USB_DIR_OUT) out=ep;
                }
            }
            if (in==null || out==null) continue;
            UsbDeviceConnection connection=usbManager.openDevice(device);
            if (connection!=null && connection.claimInterface(intf,true)) {
                usbConnection=connection; usbMidiInterface=intf; usbMidiIn=in; usbMidiOut=out;
                usbDeviceLabel=(device.getProductName()==null?"USB MIDI":device.getProductName())+
                    "  ·  "+String.format(java.util.Locale.US,"%04X:%04X",device.getVendorId(),device.getProductId());
                usbStatus="USB MIDI INTERFACE OPEN";
                if (body!=null) refreshCurrentScreen();
                if(!pedalHandshakeRunning){
                    pedalHandshakeRunning=true;
                    new Thread(()->{
                        boolean ok=connectAndReadPedal();
                        runOnUiThread(()->{
                            pedalHandshakeRunning=false;
                            if(ok) usbStatus="ZOOM G3n READY";
                            if(body!=null) refreshCurrentScreen();
                        });
                    }).start();
                }
                return;
            }
            if (connection!=null) connection.close();
        }
        usbStatus="MIDI DEVICE FOUND — COULD NOT OPEN ENDPOINTS";
        usbDeviceLabel="";
        if (body!=null) showRemote();
    }
    private void closeUsbMidi() {
        if (usbConnection!=null) {
            try { if (usbMidiInterface!=null) usbConnection.releaseInterface(usbMidiInterface); } catch(Exception ignored) {}
            try { usbConnection.close(); } catch(Exception ignored) {}
        }
        usbConnection=null; usbMidiInterface=null; usbMidiIn=null; usbMidiOut=null;
    }

    private boolean sendUsbMidiSysEx(byte[] body) {
        if (usbConnection==null || usbMidiOut==null) return false;
        byte[] msg=new byte[body.length+2]; msg[0]=(byte)0xF0;
        System.arraycopy(body,0,msg,1,body.length); msg[msg.length-1]=(byte)0xF7;
        ByteArrayOutputStream packets=new ByteArrayOutputStream();
        for (int i=0;i<msg.length;) {
            int remain=msg.length-i, n=Math.min(3,remain), cin=(remain>3)?4:(n==1?5:n==2?6:7);
            packets.write(cin);
            for(int j=0;j<3;j++) packets.write(j<n?(msg[i+j]&255):0);
            i+=n;
        }
        byte[] data=packets.toByteArray();
        int sent=usbConnection.bulkTransfer(usbMidiOut,data,data.length,1000);
        return sent==data.length;
    }
    private byte[] readUsbMidiSysEx(int timeoutMs) {
        if (usbConnection==null || usbMidiIn==null) return null;
        long end=System.currentTimeMillis()+timeoutMs;
        ByteArrayOutputStream sx=new ByteArrayOutputStream();
        byte[] buf=new byte[64];
        while(System.currentTimeMillis()<end) {
            int n=usbConnection.bulkTransfer(usbMidiIn,buf,buf.length,100);
            if(n<=0) continue;
            for(int p=0;p+3<n;p+=4) {
                int cin=buf[p]&15, count=cin==5?1:cin==6?2:cin==7||cin==4?3:0;
                if(count==0) continue;
                for(int k=1;k<=count;k++) {
                    int v=buf[p+k]&255;
                    if(v==0xF0) sx.reset();
                    if(sx.size()<65536) sx.write(v);
                    if(v==0xF7) return sx.toByteArray();
                }
            }
        }
        return null;
    }
    private byte[] requestUsbSysEx(byte[] body, int timeoutMs) {
        if(!sendUsbMidiSysEx(body)) return null;
        return readUsbMidiSysEx(timeoutMs);
    }
    private byte[] unpackMidi7(byte[] packet,int offset,int packedLength,int rawLength){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        int end=Math.min(packet.length,offset+packedLength),p=offset;
        while(p<end&&out.size()<rawLength){
            int mask=packet[p++]&0x7F;
            for(int bit=6;bit>=0&&p<end&&out.size()<rawLength;bit--){
                int v=packet[p++]&0x7F;
                if((mask&(1<<bit))!=0)v|=0x80;
                out.write(v);
            }
        }
        byte[] result=out.toByteArray();
        return result.length==rawLength?result:null;
    }
    private byte[] packMidi7(byte[] raw){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<raw.length;i+=7){
            int mask=0,count=Math.min(7,raw.length-i),base=out.size();
            out.write(0);
            for(int j=0;j<count;j++){
                int v=raw[i+j]&0xFF;
                if((v&0x80)!=0)mask|=1<<(6-j);
                out.write(v&0x7F);
            }
            byte[] tmp=out.toByteArray();tmp[base]=(byte)mask;
            out.reset();out.write(tmp,0,tmp.length);
        }
        return out.toByteArray();
    }
    private byte[] downloadPatchData(int location){
        int bs=pedalBankSize>0?pedalBankSize:3;
        int b=location/bs,slot=location%bs;
        byte[] reply=requestUsbSysEx(new byte[]{0x52,0x00,0x6E,0x09,0x00,(byte)b,(byte)slot},2500);
        if(reply==null||reply.length<12)return null;
        int rawLength=((reply[9]&0x7F)<<7)|(reply[8]&0x7F);
        int packedLength=rawLength+(rawLength/7)+1;
        if(rawLength<=0||reply.length<10+packedLength)return null;
        return unpackMidi7(reply,10,packedLength,rawLength);
    }
    private boolean uploadPatchData(int location,byte[] raw){
        int bs=pedalBankSize>0?pedalBankSize:3;
        int b=location/bs,slot=location%bs;
        byte[] packed=packMidi7(raw);
        ByteArrayOutputStream packet=new ByteArrayOutputStream();
        packet.write(0x52);packet.write(0x00);packet.write(0x6E);packet.write(0x08);packet.write(0x00);
        packet.write(b&0x7F);packet.write(slot&0x7F);
        packet.write(raw.length&0x7F);packet.write((raw.length>>7)&0x7F);
        packet.write(packed,0,packed.length);
        java.util.zip.CRC32 crc32=new java.util.zip.CRC32();crc32.update(raw);
        long crc=crc32.getValue()^0xFFFFFFFFL;
        for(int i=0;i<4;i++)packet.write((int)((crc>>(7*i))&0x7F));
        packet.write((int)((crc>>28)&0x0F));
        if(!sendUsbMidiSysEx(packet.toByteArray()))return false;
        return readUsbMidiSysEx(2200)!=null;
    }
    private boolean togglePatchEffect(int effectIndex){
        int location=selectedPatch-1;
        if(midiProgram>=0&&pedalBankSize>0)location=midiBank*pedalBankSize+midiProgram;
        byte[] raw=downloadPatchData(location);
        if(raw==null||raw.length<32)return false;
        int fxCount=(raw[12]&0xFF)|((raw[13]&0xFF)<<8)|((raw[14]&0xFF)<<16)|((raw[15]&0xFF)<<24);
        int marker=-1;
        for(int i=0;i<=raw.length-4;i++){
            if(raw[i]=='E'&&raw[i+1]=='D'&&raw[i+2]=='T'&&raw[i+3]=='B'){marker=i;break;}
        }
        if(marker<0||effectIndex<0||effectIndex>=fxCount||marker+8>raw.length)return false;
        int edtLength=(raw[marker+4]&0xFF)|((raw[marker+5]&0xFF)<<8)|((raw[marker+6]&0xFF)<<16)|((raw[marker+7]&0xFF)<<24);
        int effectByte=marker+8+effectIndex*24;
        if(edtLength<(effectIndex+1)*24||effectByte>=raw.length)return false;
        raw[effectByte]=(byte)(raw[effectByte]^0x01);
        return uploadPatchData(location,raw);
    }
    private boolean connectAndReadPedal() {
        try {
            byte[] hello=requestUsbSysEx(new byte[]{0x52,0x00,0x6E,0x50},1500);
            if(hello==null){usbStatus="G3n DID NOT ANSWER INITIAL SYSEX";return false;}
            requestUsbSysEx(new byte[]{0x7E,0x00,0x06,0x01},1200);
            byte[] model=requestUsbSysEx(new byte[]{0x52,0x00,0x6E,0x58,0x02},1500);
            if(model!=null&&model.length>8&&(model[8]&0x7F)!=0x02){
                usbStatus="CONNECTED DEVICE IS NOT G3n";return false;
            }
            byte[] reply=requestUsbSysEx(new byte[]{0x52,0x00,0x6E,0x44},1800);
            if(reply==null||reply.length<14||(reply[4]&255)!=0x43){
                usbStatus="USB OPEN — PEDAL INFO RESPONSE INVALID";return false;
            }
            pedalPatchCount=((reply[6]&0x7F)<<7)|(reply[5]&0x7F);
            pedalPatchSize=((reply[8]&0x7F)<<7)|(reply[7]&0x7F);
            if(reply.length>13)pedalBankSize=((reply[12]&0x7F)<<7)|(reply[11]&0x7F);
            if(pedalBankSize<=0)pedalBankSize=3;
            byte[] pcMode=requestUsbSysEx(new byte[]{0x52,0x00,0x6E,0x52},1500);
            if(pcMode==null){usbStatus="G3n INFO OK — PC MODE ACK MISSING";return false;}
            sendUsbMidiSysEx(new byte[]{0x52,0x00,0x6E,0x33});
            midiBank=0;midiProgram=-1;
            long until=System.currentTimeMillis()+600;
            byte[] packet=new byte[64];
            while(System.currentTimeMillis()<until&&usbConnection!=null){
                int n=usbConnection.bulkTransfer(usbMidiIn,packet,packet.length,80);
                if(n<4)continue;
                for(int p=0;p+3<n;p+=4){
                    int cin=packet[p]&15,a=packet[p+1]&255,b=packet[p+2]&255,c=packet[p+3]&255;
                    if(cin==0xB&&a==0xB0&&b==32)midiBank=c;
                    else if(cin==0xC&&a==0xC0)midiProgram=b;
                }
            }
            if(midiProgram>=0)pedalCurrentPatch=midiBank*pedalBankSize+midiProgram+1;
            if(pedalCurrentPatch>0){selectedPatch=pedalCurrentPatch;bank=((selectedPatch-1)/3)+1;selectedSlot=(selectedPatch-1)%3;}
            usbStatus="ZOOM G3n CONNECTED · "+pedalPatchCount+" PATCHES · MIDI PC MODE ON";
            return true;
        }catch(Exception e){
            usbStatus="MIDI HANDSHAKE ERROR: "+e.getClass().getSimpleName();return false;
        }
    }

    @Override protected void onDestroy() {
        stopTuner();
        closeUsbMidi();
        if (usbReceiver!=null) try { unregisterReceiver(usbReceiver); } catch(Exception ignored) {}
        super.onDestroy();
    }
    private void loadSongs() {
        try { songs = new JSONArray(prefs.getString("songs", "[]")); }
        catch (Exception e) { songs = new JSONArray(); }
    }
    private void saveSongs() { prefs.edit().putString("songs", songs.toString()).apply(); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(radius); return d;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(1); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(0); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private void pad(View v, int all) { v.setPadding(all,all,all,all); }
    private TextView button(String label, int color, Runnable action) {
        TextView b=text(label,14,color,true); b.setGravity(Gravity.CENTER); pad(b,13);
        b.setBackground(shape(panel,22)); b.setOnClickListener(v->action.run()); return b;
    }
    private void base(String title, String subtitle, int activeTab) {
        LinearLayout root=column(); root.setBackgroundColor(bg); root.setPadding(16,14,16,10);
        if(title!=null&&!title.isEmpty()){
            root.addView(text("CHORDWORLD  /  G3n EDITION",11,green,true));
            TextView h=text(title,24,Color.WHITE,true);
            LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2); hp.topMargin=8; root.addView(h,hp);
            if(subtitle!=null&&!subtitle.isEmpty()){
                TextView sub=text(subtitle,12,0xff9baabd,false);
                LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2); sp.topMargin=3; root.addView(sub,sp);
            }
        }
        body=column(); LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,0,1); bp.topMargin=10; root.addView(body,bp);
        setContentView(root);
    }
    private EditText edit(String hint, int lines) {
        EditText e=new EditText(this); e.setHint(hint); e.setHintTextColor(0xff738196); e.setTextColor(Color.WHITE);
        e.setTextSize(15); e.setPadding(14,10,14,10); e.setBackground(shape(panel,16));
        e.setMinLines(lines); if(lines>1) e.setGravity(Gravity.TOP); return e;
    }
    private void showSongs() {
        liveScreen = false;
        songsScreen = true;
        base("Your songbook","Add your own chord sheets and keep them offline.",0);
        EditText search=edit("Search saved songs or artists",1); search.setSingleLine(true); body.addView(search);
        LinearLayout filters=row();
        TextView all=button("ALL SONGS",favoritesOnly?0xffc3cede:green,()->{favoritesOnly=false;showSongs();});
        TextView fav=button("★ FAVORITES",favoritesOnly?green:0xffc3cede,()->{favoritesOnly=true;showSongs();});
        filters.addView(all,new LinearLayout.LayoutParams(0,-2,1));
        filters.addView(fav,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams flp=new LinearLayout.LayoutParams(-1,-2); flp.topMargin=9; body.addView(filters,flp);
        TextView add=button("+  ADD SONG",green,()->addSongDialog());
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2); ap.topMargin=9; body.addView(add,ap);
        LinearLayout onlineBox=column(); pad(onlineBox,12); onlineBox.setBackground(shape(panel,18));
        TextView onlineTitle=text("UNIFIED CHORD + LYRICS SEARCH",11,green,true); onlineBox.addView(onlineTitle);
        TextView onlineHint=text("One search for both: preview and save lyrics here, or open matching guitar chord charts on the web.",11,0xff9baabd,false);
        LinearLayout.LayoutParams ohp=new LinearLayout.LayoutParams(-1,-2); ohp.topMargin=4; onlineBox.addView(onlineHint,ohp);
        EditText onlineInput=edit("Song / artist / band name",1); onlineInput.setSingleLine(true); onlineInput.setText(onlineSearchText);
        LinearLayout.LayoutParams oip=new LinearLayout.LayoutParams(-1,-2); oip.topMargin=8; onlineBox.addView(onlineInput,oip);
        TextView onlineGo=button(onlineSearching?"SEARCHING LYRICS…":"SEARCH CHORDS + LYRICS",blue,()->{
            String q=onlineInput.getText().toString().trim();
            if(q.isEmpty()){toast("Enter a song title or artist");return;}
            onlineSearchText=q; searchOnlineSongs(q);
        });
        LinearLayout.LayoutParams ogp=new LinearLayout.LayoutParams(-1,-2); ogp.topMargin=8; onlineBox.addView(onlineGo,ogp);
        TextView onlineStatus=text(onlineSearchStatus,11,0xff9baabd,false);
        LinearLayout.LayoutParams osp=new LinearLayout.LayoutParams(-1,-2); osp.topMargin=7; onlineBox.addView(onlineStatus,osp);
        LinearLayout onlineList=column();
        for(int i=0;i<onlineResults.length();i++){
            JSONObject result=onlineResults.optJSONObject(i); if(result==null)continue;
            String title=result.optString("trackName","Unknown title"), artist=result.optString("artistName","Unknown artist");
            TextView item=button(title+"\n"+artist,0xffe4edf7,()->showOnlineSong(result));
            item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.topMargin=6;onlineList.addView(item,rp);
        }
        if(onlineResults.length()>0) onlineBox.addView(onlineList);
        TextView chordWeb=button("OPEN CHORD CHART RESULTS  ↗",green,()->openChordSearch(onlineInput.getText().toString().trim()));
        LinearLayout.LayoutParams cwp=new LinearLayout.LayoutParams(-1,-2);cwp.topMargin=8;onlineBox.addView(chordWeb,cwp);
        LinearLayout.LayoutParams obp=new LinearLayout.LayoutParams(-1,-2);obp.topMargin=10;body.addView(onlineBox,obp);
        TextView label=text((favoritesOnly?"FAVORITES":"OFFLINE SONGBOOK")+"  ·  "+songs.length()+" SONGS SAVED",11,green,true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=20; body.addView(label,lp);
        LinearLayout list=column(); ScrollView scroll=new ScrollView(this); scroll.addView(list);
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,0,1); slp.topMargin=8; body.addView(scroll,slp);
        Runnable refresh=()->{
            list.removeAllViews(); String q=search.getText().toString().toLowerCase();
            for(int i=songs.length()-1;i>=0;i--) try {
                JSONObject song=songs.getJSONObject(i); String title=song.optString("title"), artist=song.optString("artist");
                if(favoritesOnly && !song.optBoolean("favorite",false)) continue;
                if(!title.toLowerCase().contains(q)&&!artist.toLowerCase().contains(q)) continue;
                LinearLayout card=column(); pad(card,16); card.setBackground(shape(panel,18));
                card.addView(text((song.optBoolean("favorite",false)?"★  ":"")+title,17,song.optBoolean("favorite",false)?green:Color.WHITE,true));
                card.addView(text(artist,12,0xff9baabd,false));
                card.setOnClickListener(v->{activeSong=song; transpose=0; showSongDetail();});
                card.setOnLongClickListener(v->{new AlertDialog.Builder(this).setTitle("Remove song?")
                    .setMessage("Remove "+title+" from your offline songbook?")
                    .setNegativeButton("CANCEL",null).setPositiveButton("REMOVE",(d,w)->{removeSong(song);showSongs();}).show();return true;});
                LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2); cp.bottomMargin=9; list.addView(card,cp);
            } catch(Exception ignored) {}
            if(list.getChildCount()==0){ TextView empty=text(songs.length()==0?"Your songbook is empty. Add a chord sheet to start.":"No matching songs found.",14,0xff9baabd,false);
                empty.setGravity(Gravity.CENTER); pad(empty,24); list.addView(empty); }
        };
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){} public void onTextChanged(CharSequence s,int st,int before,int count){refresh.run();} public void afterTextChanged(Editable e){}});
        refresh.run();
    }
    private String httpGet(String address) {
        HttpURLConnection c=null;
        try {
            c=(HttpURLConnection)new URL(address).openConnection();
            c.setRequestMethod("GET");c.setConnectTimeout(9000);c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
            c.setRequestProperty("Accept","application/json,text/html,*/*");
            int code=c.getResponseCode();InputStream in=code>=200&&code<300?c.getInputStream():c.getErrorStream();
            if(in==null)return "";
            BufferedReader br=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder();String line;while((line=br.readLine())!=null){out.append(line).append('\n');if(out.length()>1800000)break;}
            br.close();return code>=200&&code<300?out.toString():"";
        } catch(Exception e){return "";} finally{if(c!=null)c.disconnect();}
    }
    private String cleanWebText(String html) {
        if(html==null)return "";
        String x=html.replaceAll("(?is)<script[^>]*>.*?</script>"," ").replaceAll("(?is)<style[^>]*>.*?</style>"," ");
        x=x.replaceAll("(?i)<br\\s*/?>","\n").replaceAll("(?i)</p>|</div>|</li>|</tr>","\n");
        x=x.replaceAll("<[^>]+>"," ");
        x=x.replace("&amp;","&").replace("&quot;","\"").replace("&#39;","'").replace("&nbsp;"," ").replace("&lt;","<").replace("&gt;",">");
        x=x.replaceAll("[ \\t]+"," ").replaceAll("\n[ \\t]+","\n").trim();
        return x;
    }
    private String findChordChart(String query) {
        try {
            String q=URLEncoder.encode(query+" guitar chords lyrics chordtela OR chords.web.id OR ultimate-guitar","UTF-8");
            String html=httpGet("https://www.google.com/search?q="+q+"&num=8");
            java.util.regex.Matcher m=Pattern.compile("https?://[^\\\"& ]+").matcher(html);
            java.util.LinkedHashSet<String> urls=new java.util.LinkedHashSet<>();
            while(m.find()){
                String u=m.group().replace("&amp;","&");
                if((u.contains("chordtela.com")||u.contains("chords.web.id")||u.contains("ultimate-guitar.com"))&&!u.contains("google.com"))urls.add(u);
                if(urls.size()>=5)break;
            }
            for(String u:urls){
                String page=httpGet(u);
                if(page.length()<500)continue;
                String plain=cleanWebText(page);
                java.util.regex.Matcher cm=Pattern.compile("(?m)^.{0,90}(?:[A-G](?:#|b)?m?(?:7|sus4|sus2|maj7)?)(?:\\s{1,5}[A-G](?:#|b)?m?(?:7|sus4|sus2|maj7)?){2,}.{0,90}$").matcher(plain);
                StringBuilder excerpt=new StringBuilder();
                int count=0;
                while(cm.find()&&count<45){excerpt.append(cm.group().trim()).append('\n');count++;}
                if(excerpt.length()>80)return excerpt.toString().trim();
                if(plain.length()>2500)return plain.substring(0,Math.min(6500,plain.length()));
            }
            if(!html.isEmpty()){
                String snippets=cleanWebText(html);
                if(snippets.length()>250)return "Found chord-search pages, but the chart provider blocked automatic reading. Search results were located; no verified chord sheet could be extracted.";
            }
        }catch(Exception ignored){}
        return "";
    }
    private void searchOnlineSongs(String query) {
        onlineSearching=true;onlineSearchText=query;
        onlineSearchStatus="Mencari Google di dalam ChordWorld…";
        try {
            String q=URLEncoder.encode(query+" chord lirik","UTF-8");
            chordWebUrl="https://www.google.com/search?igu=1&q="+q;
        } catch(Exception e) {
            chordWebUrl="https://www.google.com/";
        }
        onlineSearching=false;
        showLive();
    }
    private void saveOnlineResult() {
        if(onlineLyricsText.trim().isEmpty()&&onlineChordText.trim().isEmpty()){toast("No result to save yet");return;}
        JSONObject song=new JSONObject();
        try{
            song.put("title",onlineSearchTitle);song.put("artist",onlineSearchArtist);
            song.put("lyrics",onlineLyricsText+(onlineChordText.isEmpty()?"":"\n\n[GUITAR CHORD CHART]\n"+onlineChordText));
            song.put("source","Multi-source search");songs.put(song);saveSongs();activeSong=song;transpose=0;toast("Saved combined result offline");
        }catch(Exception e){toast("Couldn't save this result");}
    }
    private void showOnlineSong(JSONObject result) {
        songsScreen=false; liveScreen=false;
        String title=result.optString("trackName","Unknown title");
        String artist=result.optString("artistName","Unknown artist");
        String lyrics=result.optString("plainLyrics","");
        if(lyrics.isEmpty()) lyrics=result.optString("syncedLyrics","");
        lyrics=lyrics.replaceAll("\\[\\d{2}:\\d{2}\\.\\d{2}\\]\\s?","");
        final String songLyrics=lyrics;
        base(title,"ONLINE RESULT  ·  "+artist,0);
        TextView source=text("Lyrics supplied by LRCLIB. Chord arrangements may not be included.",11,0xff9baabd,false);
        body.addView(source);
        ScrollView scroll=new ScrollView(this);
        TextView sheet=text(songLyrics.isEmpty()?"No lyrics text is available for this result.":songLyrics,16,Color.WHITE,false);
        sheet.setLineSpacing(4,1.05f);pad(sheet,14);sheet.setBackground(shape(panel,16));scroll.addView(sheet);
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,0,1);slp.topMargin=10;body.addView(scroll,slp);
        TextView save=button("SAVE TO OFFLINE SONGBOOK",green,()->{
            if(songLyrics.trim().isEmpty()){toast("No lyrics available to save");return;}
            JSONObject song=new JSONObject();
            try{song.put("title",title);song.put("artist",artist);song.put("lyrics",songLyrics);song.put("source","LRCLIB");songs.put(song);saveSongs();activeSong=song;transpose=0;toast("Saved to offline songbook");showSongDetail();}
            catch(Exception e){toast("Couldn't save this song");}
        });
        LinearLayout.LayoutParams svp=new LinearLayout.LayoutParams(-1,-2);svp.topMargin=10;body.addView(save,svp);
        TextView back=button("BACK TO SONG SEARCH",blue,()->showSongs());
        LinearLayout.LayoutParams bkp=new LinearLayout.LayoutParams(-1,-2);bkp.topMargin=8;body.addView(back,bkp);
    }
    private void openChordSearch(String query) {
        if(query==null||query.trim().isEmpty()){toast("Enter a song title or artist first");return;}
        try {
            String q=URLEncoder.encode(query+" chord lirik","UTF-8");
            chordWebUrl="https://www.google.com/search?igu=1&q="+q;
            onlineSearchText=query;
            onlineSearchStatus="Mencari Google di dalam ChordWorld…";
            showLive();
        } catch(Exception e){toast("Couldn't start Google search");}
    }
    private void removeSong(JSONObject target) {
        JSONArray next=new JSONArray();
        for(int i=0;i<songs.length();i++) {
            JSONObject item=songs.optJSONObject(i);
            if(item!=target) next.put(item);
        }
        songs=next; saveSongs();
    }
    private void addSongDialog() {
        LinearLayout form=column(); form.setPadding(4,4,4,4);
        EditText title=edit("Song title",1), artist=edit("Artist / key / notes",1), lyrics=edit("Paste your lyrics and chords here. Put chords in brackets, e.g. [G]Hello [D]world.",8);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.bottomMargin=9;
        form.addView(title,p); form.addView(artist,p); form.addView(lyrics,new LinearLayout.LayoutParams(-1,-2));
        ScrollView sc=new ScrollView(this); sc.addView(form);
        new AlertDialog.Builder(this).setTitle("Add to offline songbook").setView(sc)
          .setNegativeButton("CANCEL",null).setPositiveButton("SAVE",(d,w)->{
            String t=title.getText().toString().trim(); if(t.isEmpty()){toast("Song title is required");return;}
            JSONObject song=new JSONObject(); try{song.put("title",t);song.put("artist",artist.getText().toString().trim());song.put("lyrics",lyrics.getText().toString());songs.put(song);saveSongs();}catch(Exception ignored){}
            showSongs(); toast("Saved offline");
          }).show();
    }
    private void showSongDetail() {
        liveScreen = false;
        songsScreen = false;
        if(activeSong==null){showSongs();return;}
        base(activeSong.optString("title"),activeSong.optString("artist")+"  ·  OFFLINE SONG",0);
        LinearLayout controls=row();
        controls.addView(button("−",blue,()->{transpose--;renderSong();}),new LinearLayout.LayoutParams(0,-2,1));
        TextView key=text("TRANSPOSE  "+(transpose>0?"+":"")+transpose,12,green,true); key.setGravity(Gravity.CENTER);
        controls.addView(key,new LinearLayout.LayoutParams(0,-2,2));
        controls.addView(button("+",green,()->{transpose++;renderSong();}),new LinearLayout.LayoutParams(0,-2,1));
        body.addView(controls);
        TextView favorite=button(activeSong.optBoolean("favorite",false)?"★  FAVORITED":"☆  ADD FAVORITE",
            activeSong.optBoolean("favorite",false)?green:blue,()->{
                try{activeSong.put("favorite",!activeSong.optBoolean("favorite",false));saveSongs();showSongDetail();}
                catch(Exception ignored){}
            });
        LinearLayout.LayoutParams favp=new LinearLayout.LayoutParams(-1,-2);favp.topMargin=8;body.addView(favorite,favp);
        ScrollView sc=new ScrollView(this); TextView sheet=text("",18,Color.WHITE,false); sheet.setLineSpacing(5,1.1f); pad(sheet,16); sheet.setBackground(shape(panel,18));
        sc.addView(sheet); LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,0,1); sp.topMargin=12; body.addView(sc,sp);
        sheet.setText(highlightChords(transposed(activeSong.optString("lyrics"),transpose)));
        LinearLayout actions=row();
        actions.addView(button("BACK",blue,()->showSongs()),new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(button("USE IN PERFORMANCE",green,()->showLive()),new LinearLayout.LayoutParams(0,-2,2));
        LinearLayout.LayoutParams xp=new LinearLayout.LayoutParams(-1,-2); xp.topMargin=10; body.addView(actions,xp);
    }
    private SpannableString highlightChords(String source) {
        SpannableString styled=new SpannableString(source);
        Matcher m=Pattern.compile("\\[[A-G](?:#|b)?(?:m|maj7|m7|7|sus2|sus4|dim|aug|add9)?(?:/[A-G](?:#|b)?)?\\]").matcher(source);
        while(m.find()) {
            styled.setSpan(new ForegroundColorSpan(green),m.start(),m.end(),0);
            styled.setSpan(new StyleSpan(Typeface.BOLD),m.start(),m.end(),0);
        }
        return styled;
    }
    private String transposed(String source,int steps) {
        Pattern pattern=Pattern.compile("\\[([A-G](?:#|b)?(?:m|maj7|m7|7|sus2|sus4|dim|aug|add9)?(?:/[A-G](?:#|b)?)?)\\]");
        Matcher m=pattern.matcher(source); StringBuffer out=new StringBuffer();
        while(m.find()){String chord=m.group(1); String changed=transposeChord(chord,steps); m.appendReplacement(out,Matcher.quoteReplacement("["+changed+"]"));}
        m.appendTail(out); return out.toString();
    }
    private String transposeChord(String chord,int steps) {
        String[] notes={"C","C#","D","D#","E","F","F#","G","G#","A","A#","B"};
        Matcher m=Pattern.compile("^([A-G](?:#|b)?)(.*)$").matcher(chord); if(!m.matches())return chord;
        String root=m.group(1),tail=m.group(2); int n=noteIndex(root); if(n<0)return chord;
        String result=notes[(n+steps%12+12)%12]+tail;
        Matcher slash=Pattern.compile("/([A-G](?:#|b)?)$").matcher(result);
        if(slash.find()){int x=noteIndex(slash.group(1)); if(x>=0)result=result.substring(0,slash.start(1))+notes[(x+steps%12+12)%12];}
        return result;
    }
    private int noteIndex(String n){String[] a={"C","C#","D","D#","E","F","F#","G","G#","A","A#","B"};String[] b={"Db","Eb","Gb","Ab","Bb"};int[] bi={1,3,6,8,10};for(int i=0;i<a.length;i++)if(a[i].equals(n))return i;for(int i=0;i<b.length;i++)if(b[i].equals(n))return bi[i];return -1;}
    private void renderSong(){showSongDetail();}
    private void showRemote() {
        liveScreen = false;
        songsScreen = false;
        base("G3n Remote","USB MIDI · Zoom SysEx handshake and live pedal status.",1);
        int statusColor=usbConnection!=null?green:0xffffbd69;
        TextView status=text("●  "+usbStatus,12,statusColor,true); pad(status,14); status.setBackground(shape(panel,18)); body.addView(status);
        if (!usbDeviceLabel.isEmpty()) { TextView device=text(usbDeviceLabel,11,0xff9baabd,false); LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(-1,-2); dp.topMargin=5; body.addView(device,dp); }
        TextView scan=button("SCAN USB / OTG",blue,()->scanUsb()); LinearLayout.LayoutParams scanp=new LinearLayout.LayoutParams(-1,-2); scanp.topMargin=8; body.addView(scan,scanp);
        TextView connect=button("CONNECT & READ PEDAL",green,()->{
            if(usbConnection==null){toast("Connect Zoom G3n with OTG first");return;}
            usbStatus="SENDING ZOOM SYSEX HANDSHAKE…"; showRemote();
            new Thread(()->{
                boolean ok=connectAndReadPedal();
                runOnUiThread(()->{showRemote();toast(ok?"Zoom G3n responded":"No valid pedal reply yet");});
            }).start();
        }); LinearLayout.LayoutParams conp=new LinearLayout.LayoutParams(-1,-2); conp.topMargin=8; body.addView(connect,conp);
        if(pedalPatchCount>0) {
            TextView info=text("PEDAL ONLINE  ·  "+pedalPatchCount+" PATCHES  ·  "+pedalPatchSize+" BYTES/PATCH  ·  "+pedalBankSize+" PATCHES/BANK",11,green,true);
            LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2); ip.topMargin=10; body.addView(info,ip);
            if(pedalCurrentPatch>0) { TextView current=text("CURRENT PATCH  "+pedalCurrentPatch,16,Color.WHITE,true); LinearLayout.LayoutParams curp=new LinearLayout.LayoutParams(-1,-2); curp.topMargin=5; body.addView(current,curp); }
        }
        LinearLayout banks=row(); banks.setGravity(Gravity.CENTER);
        banks.addView(button("‹",blue,()->changeBank(-1)));
        TextView b=text(String.format(java.util.Locale.US,"BANK  %02d / 50",bank),19,Color.WHITE,true); b.setGravity(Gravity.CENTER);
        banks.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        banks.addView(button("›",blue,()->changeBank(1)));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.topMargin=18;body.addView(banks,bp);
        LinearLayout tempo=row(); TextView bpmView=text("TAP TEMPO  ·  "+bpm+" BPM",13,green,true); bpmView.setGravity(Gravity.CENTER);
        tempo.addView(bpmView,new LinearLayout.LayoutParams(0,-2,2));
        tempo.addView(button("TAP",blue,()->tapTempo()),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=14;body.addView(tempo,tp);
        TextView fsLabel=text("STOMP / FOOTSWITCH",11,green,true);LinearLayout.LayoutParams flp=new LinearLayout.LayoutParams(-1,-2);flp.topMargin=18;body.addView(fsLabel,flp);
        LinearLayout stompRow=row(); stompRow.setGravity(Gravity.CENTER);
        for(int i=0;i<3;i++){final int n=i;TextView pedal=text((stompOn[i]?"● ON":"○ OFF")+"\nSTOMP "+(i+1),12,stompOn[i]?green:0xffc3cede,true);
            pedal.setGravity(Gravity.CENTER);pad(pedal,12);pedal.setBackground(shape(panel,18));pedal.setOnClickListener(v->toggleStomp(n));
            LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,-2,1);pp.setMargins(3,8,3,0);stompRow.addView(pedal,pp);}
        body.addView(stompRow);
        LinearLayout fsRow=row();fsRow.setGravity(Gravity.CENTER);
        for(int i=0;i<3;i++){final int n=i;TextView fs=button("FS"+(i+1),stompOn[i]?green:blue,()->toggleStomp(n));
            LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,-2,1);fp.setMargins(3,8,3,0);fsRow.addView(fs,fp);}
        body.addView(fsRow);
        for(int i=1;i<=3;i++){final int p=i;TextView patch=text((selectedPatch==i?"●  ":"○  ")+"PATCH 0"+i+"     —     NOT LOADED",14,selectedPatch==i?green:0xffd7e2ee,true);
            pad(patch,18);patch.setBackground(shape(panel,18));patch.setOnClickListener(v->{selectedPatch=p;showRemote();});
            LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.topMargin=10;body.addView(patch,pp);}
        TextView note=text("This build sends the Zoom editor handshake and reads pedal storage information/current patch when the device replies. Patch switching and live stomp editing are not enabled until confirmed on your physical G3n.",12,0xff9baabd,false);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=20;body.addView(note,np);
    }
    private void refreshCurrentScreen(){if(liveScreen)showLive();else showRemote();}
    private void toggleStomp(int index){
        if(usbConnection==null){toast("Connect G3n via OTG first");return;}
        final int effect=index;
        new Thread(()->{
            boolean ok=togglePatchEffect(effect);
            runOnUiThread(()->{
                if(ok){stompOn[effect]=!stompOn[effect];usbStatus="PATCH EFFECT "+(effect+1)+" UPDATED";showLive();toast("Effect state sent to G3n");}
                else toast("Effect update failed — check G3n connection and current patch");
            });
        }).start();
    }
    private void tapTempo(){long now=System.currentTimeMillis();if(lastTapTime>0){long gap=now-lastTapTime;if(gap>=250&&gap<=2000)bpm=(int)Math.round(60000.0/gap);}lastTapTime=now;refreshCurrentScreen();}
    private void changeBank(int delta){
        bank=((bank-1+delta+50)%50)+1;selectedPatch=(bank-1)*3+selectedSlot+1;
        prefs.edit().putInt("bank",bank).apply();
        if(usbConnection!=null&&pedalMode==0)sendUsbProgramChange(bank-1,selectedSlot);
        refreshCurrentScreen();
    }
    private void selectMemoryPatch(int slot){
        selectedSlot=Math.max(0,Math.min(2,slot));
        selectedPatch=(bank-1)*3+selectedSlot+1;
        if(usbConnection==null){toast("Connect G3n via OTG to switch the real patch");refreshCurrentScreen();return;}
        boolean ok=sendUsbProgramChange(bank-1,selectedSlot);
        usbStatus=ok?"PROGRAM CHANGE SENT  ·  PATCH "+String.format(java.util.Locale.US,"%03d",selectedPatch):"FAILED TO SEND PROGRAM CHANGE";
        refreshCurrentScreen();
    }
    private boolean sendUsbMidiShort(int cin,int status,int data1,int data2){
        if(usbConnection==null||usbMidiOut==null)return false;
        byte[] packet={(byte)cin,(byte)status,(byte)data1,(byte)data2};
        int sent=usbConnection.bulkTransfer(usbMidiOut,packet,packet.length,1000);
        return sent==packet.length;
    }
    private boolean sendUsbProgramChange(int bankIndex,int slot){
        if(usbConnection==null)return false;
        boolean bankOk=sendUsbMidiShort(0x0B,0xB0,32,bankIndex&0x7F);
        boolean pcOk=sendUsbMidiShort(0x0C,0xC0,slot&0x7F,0);
        return bankOk&&pcOk;
    }
    private EditText unifiedSearchInput;
    private TextView unifiedSearchStatus;
    private WebView chordWebView;
    private void showLive() {
        liveScreen=true; songsScreen=false;
        base("","",2);

        // Compact G3n controller: keep the controls, remove the old status/scan/connect panels.
        LinearLayout modes=row();
        modes.addView(button("MEMORY",pedalMode==0?green:blue,()->{pedalMode=0;showLive();}),new LinearLayout.LayoutParams(0,-2,1));
        modes.addView(button("STOMP",pedalMode==1?green:blue,()->{pedalMode=1;showLive();}),new LinearLayout.LayoutParams(0,-2,1));
        body.addView(modes);

        if(pedalMode==0){
            LinearLayout banks=row(); banks.setGravity(Gravity.CENTER);
            banks.addView(button("BANK −",blue,()->changeBank(-1)),new LinearLayout.LayoutParams(0,-2,1));
            TextView bankView=text(String.format(java.util.Locale.US,"BANK %02d / 50",bank),13,Color.WHITE,true);
            bankView.setGravity(Gravity.CENTER);
            banks.addView(bankView,new LinearLayout.LayoutParams(0,-2,1));
            banks.addView(button("BANK +",blue,()->changeBank(1)),new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.topMargin=5;body.addView(banks,bp);
            LinearLayout patches=row(); patches.setGravity(Gravity.CENTER);
            for(int i=0;i<3;i++){
                final int slot=i; int patchNo=(bank-1)*3+i+1;
                TextView p=button("FS"+(i+1)+"  ·  "+String.format(java.util.Locale.US,"%03d",patchNo),selectedSlot==i?green:blue,()->selectMemoryPatch(slot));
                LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,-2,1);pp.setMargins(3,4,3,0);patches.addView(p,pp);
            }
            body.addView(patches);
        } else {
            LinearLayout fs=row(); fs.setGravity(Gravity.CENTER);
            for(int i=0;i<3;i++){
                final int n=i;
                TextView f=button((stompOn[i]?"● ON":"○ OFF")+"  FS"+(i+1),stompOn[i]?green:blue,()->toggleStomp(n));
                LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,-2,1);fp.setMargins(3,4,3,0);fs.addView(f,fp);
            }
            body.addView(fs);
        }
        LinearLayout tempo=row();
        TextView bpmView=text("TAP TEMPO  ·  "+bpm+" BPM",11,green,true);bpmView.setGravity(Gravity.CENTER);
        tempo.addView(bpmView,new LinearLayout.LayoutParams(0,-2,2));
        tempo.addView(button("TAP",blue,()->tapTempo()),new LinearLayout.LayoutParams(0,-2,1));
        tempo.addView(button(tunerVisible?"CLOSE TUNER":"TUNER",tunerVisible?green:blue,()->{
            if(tunerVisible){tunerVisible=false;stopTuner();showLive();}
            else if(android.os.Build.VERSION.SDK_INT>=23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},731);
            } else {tunerVisible=true;showLive();startTuner();}
        }),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=5;body.addView(tempo,tp);

        LinearLayout searchRow=row();
        unifiedSearchInput=edit("Judul lagu atau nama band",1);
        unifiedSearchInput.setSingleLine(true);
        unifiedSearchInput.setText(onlineSearchText);
        searchRow.addView(unifiedSearchInput,new LinearLayout.LayoutParams(0,-2,1));
        TextView go=button("SEARCH",green,()->{
            String q=unifiedSearchInput.getText().toString().trim();
            if(q.isEmpty()){toast("Masukkan judul lagu atau nama band");return;}
            onlineSearchText=q; searchOnlineSongs(q);
        });
        LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-2,-2);gp.leftMargin=7;searchRow.addView(go,gp);
        LinearLayout.LayoutParams srp=new LinearLayout.LayoutParams(-1,-2);srp.topMargin=7;body.addView(searchRow,srp);

        unifiedSearchStatus=text(onlineSearchStatus,10,0xff9baabd,false);
        LinearLayout.LayoutParams usp=new LinearLayout.LayoutParams(-1,-2);usp.topMargin=3;body.addView(unifiedSearchStatus,usp);

        if(tunerVisible){
            LinearLayout tuner=column(); tuner.setGravity(Gravity.CENTER); tuner.setBackground(shape(panel,22)); tuner.setPadding(14,20,14,20);
            TextView label=text("GUITAR / BASS CHROMATIC TUNER",11,green,true); label.setGravity(Gravity.CENTER); tuner.addView(label);
            tunerNoteView=text("--",54,Color.WHITE,true); tunerNoteView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=12;tuner.addView(tunerNoteView,np);
            tunerFreqView=text("Play a string near your phone microphone",13,0xffc3cede,false); tunerFreqView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.topMargin=6;tuner.addView(tunerFreqView,fp);
            tunerCentsView=text("— cents",16,blue,true); tunerCentsView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=14;tuner.addView(tunerCentsView,cp);
            LinearLayout.LayoutParams up=new LinearLayout.LayoutParams(-1,0,1);up.topMargin=8;body.addView(tuner,up);
        } else {
        chordWebView=new WebView(this);
        chordWebView.setBackgroundColor(panel);
        WebSettings ws=chordWebView.getSettings();
        ws.setJavaScriptEnabled(true);ws.setDomStorageEnabled(true);ws.setLoadsImagesAutomatically(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);ws.setSupportMultipleWindows(false);
        android.webkit.CookieManager.getInstance().setAcceptCookie(true);
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(chordWebView,true);
        chordWebView.setWebChromeClient(new WebChromeClient());
        chordWebView.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url){
                return url==null || !(url.startsWith("http://") || url.startsWith("https://"));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,android.webkit.WebResourceRequest request){
                android.net.Uri uri=request.getUrl();String scheme=uri.getScheme();
                return scheme==null || !(scheme.equals("http") || scheme.equals("https"));
            }
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,String url){
                if(isAdUrl(url)) return new android.webkit.WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
                return super.shouldInterceptRequest(view,url);
            }
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,android.webkit.WebResourceRequest request){
                String url=request.getUrl().toString();
                if(isAdUrl(url)) return new android.webkit.WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
                return super.shouldInterceptRequest(view,request);
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon){
                chordWebUrl=url;
                onlineSearchStatus=url!=null && url.contains("google.")
                    ? "Google Search di dalam ChordWorld."
                    : "Halaman lagu dibuka di preview.";
                if(unifiedSearchStatus!=null)unifiedSearchStatus.setText(onlineSearchStatus);
            }
        });
        LinearLayout.LayoutParams wvp=new LinearLayout.LayoutParams(-1,0,1);
        wvp.topMargin=5;chordWebView.setMinimumHeight(0);body.addView(chordWebView,wvp);
        if(!chordWebUrl.isEmpty())chordWebView.loadUrl(chordWebUrl);
        else chordWebView.loadDataWithBaseURL(null,
            "<html><body style='background:#141c28;color:#9baabd;font-family:sans-serif;padding:24px'>Cari lagu atau band. Hasil chord dan lirik akan tampil di area ini.</body></html>",
            "text/html","UTF-8",null);
        }
    }

    private boolean isAdUrl(String value){
        if(value==null)return false;
        String u=value.toLowerCase(java.util.Locale.US);
        String[] blocked={"doubleclick.net","googlesyndication.com","googleadservices.com","adservice.google.","pagead2.googlesyndication.com","adnxs.com","adsystem.com","adform.net","taboola.com","outbrain.com","criteo.com","unityads"};
        for(String host:blocked)if(u.contains(host))return true;
        return false;
    }
    private void startTuner(){
        if(tunerRunning)return;
        tunerRunning=true;
        tunerThread=new Thread(()->{
            final int rate=44100,size=4096;
            AudioRecord recorder=null;
            try{
                int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                recorder=new AudioRecord(MediaRecorder.AudioSource.MIC,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,size*2));
                if(recorder.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException("Microphone unavailable");
                short[] samples=new short[size]; recorder.startRecording();
                while(tunerRunning){
                    int n=recorder.read(samples,0,samples.length);
                    if(n<1024)continue;
                    double sum=0;for(int i=0;i<n;i++){double v=samples[i]/32768.0;sum+=v*v;}
                    double rms=Math.sqrt(sum/n),hz=detectPitch(samples,n,rate);
                    if(hz>0&&rms>0.008){final double f=hz;tunerHandler.post(()->updateTunerDisplay(f));}
                    else tunerHandler.post(()->{if(tunerNoteView!=null){tunerNoteView.setText("--");tunerFreqView.setText("Play a string near your phone microphone");tunerCentsView.setText("Listening…");}});
                }
            }catch(Exception e){tunerHandler.post(()->{if(tunerFreqView!=null)tunerFreqView.setText("Microphone unavailable — check permission");});}
            finally{if(recorder!=null){try{recorder.stop();}catch(Exception ignored){}recorder.release();}tunerRunning=false;}
        },"ChordWorld-Tuner");
        tunerThread.start();
    }
    private void stopTuner(){tunerRunning=false;tunerThread=null;tunerNoteView=null;tunerFreqView=null;tunerCentsView=null;}
    private double detectPitch(short[] x,int n,int sampleRate){
        int minLag=45,maxLag=Math.min(650,n/2);double best=0;int bestLag=-1;
        for(int lag=minLag;lag<=maxLag;lag++){
            double corr=0,energy=0;
            for(int i=0;i<n-lag;i++){double a=x[i],b=x[i+lag];corr+=a*b;energy+=a*a+b*b;}
            double score=energy>0?(2.0*corr/energy):0;
            if(score>best){best=score;bestLag=lag;}
        }
        if(bestLag<0||best<0.72)return -1;
        return sampleRate/(double)bestLag;
    }
    private void updateTunerDisplay(double hz){
        if(!tunerVisible||tunerNoteView==null)return;
        String[] names={"C","C♯","D","D♯","E","F","F♯","G","G♯","A","A♯","B"};
        double midi=69+12*(Math.log(hz/440.0)/Math.log(2));
        int nearest=(int)Math.round(midi),note=((nearest%12)+12)%12,octave=nearest/12-1;
        double cents=(midi-nearest)*100;
        tunerNoteView.setText(names[note]+octave);
        tunerFreqView.setText(String.format(java.util.Locale.US,"%.1f Hz",hz));
        tunerCentsView.setText(String.format(java.util.Locale.US,"%+.0f cents  ·  %s",cents,Math.abs(cents)<5?"IN TUNE":cents<0?"TUNE UP":"TUNE DOWN"));
        tunerCentsView.setTextColor(Math.abs(cents)<5?green:blue);
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode==731){
            if(grantResults.length>0&&grantResults[0]==PackageManager.PERMISSION_GRANTED){tunerVisible=true;showLive();startTuner();}
            else toast("Microphone permission is needed for tuner");
        }
    }

    private void showPerformance() {
        base("Performance mode","Song display for rehearsal and live playing.",2);
        if(activeSong==null){TextView empty=text("Open a song from SONGS and tap USE IN PERFORMANCE.",15,0xffc3cede,false);empty.setGravity(Gravity.CENTER);pad(empty,25);empty.setBackground(shape(panel,20));body.addView(empty,new LinearLayout.LayoutParams(-1,0,1));}
        else {TextView name=text(activeSong.optString("title"),22,green,true);body.addView(name);TextView lyrics=text(transposed(activeSong.optString("lyrics"),transpose),18,Color.WHITE,false);lyrics.setLineSpacing(6,1.1f);pad(lyrics,16);
            lyrics.setText(highlightChords(transposed(activeSong.optString("lyrics"),transpose)));
            ScrollView sc=new ScrollView(this);sc.addView(lyrics);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);lp.topMargin=12;body.addView(sc,lp);}
        LinearLayout controls=row();controls.addView(button("SONGBOOK",blue,()->showSongs()),new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(button("G3n REMOTE",green,()->showRemote()),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=12;body.addView(controls,cp);
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
}
