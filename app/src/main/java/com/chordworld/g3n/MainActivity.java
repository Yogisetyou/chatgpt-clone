package com.chordworld.g3n;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public class MainActivity extends Activity {
    private final int bg = Color.rgb(10, 14, 22);
    private final int panel = Color.rgb(20, 28, 40);
    private final int green = Color.rgb(91, 245, 176);
    private final int blue = Color.rgb(75, 177, 255);
    private LinearLayout body;
    private int transpose = 0;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        showHome();
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(radius); return d;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void pad(View v, int all) { v.setPadding(all, all, all, all); }

    private TextView button(String label, int color, Runnable action) {
        TextView b = text(label, 14, color, true);
        b.setGravity(Gravity.CENTER); pad(b, 14);
        b.setBackground(shape(panel, 24));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void base(String title, String subtitle) {
        LinearLayout root = column();
        root.setBackgroundColor(bg);
        root.setPadding(18, 18, 18, 12);
        TextView brand = text("CHORDWORLD  /  G3n EDITION", 11, green, true);
        root.addView(brand);
        TextView heading = text(title, 27, Color.WHITE, true);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = 12; root.addView(heading, hp);
        TextView sub = text(subtitle, 13, 0xff9baabd, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = 5; root.addView(sub, sp);
        body = column();
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, 0, 1);
        bp.topMargin = 18; root.addView(body, bp);
        LinearLayout nav = row();
        nav.setBackground(shape(panel, 22));
        String[] names = {"SONGS", "G3n REMOTE", "PERFORM"};
        Runnable[] actions = {() -> showSongs(), () -> showRemote(), () -> showPerformance()};
        for (int i=0;i<names.length;i++) {
            final int n=i;
            TextView item = text(names[i], 11, i==0?green:0xffc3cede, true);
            item.setGravity(Gravity.CENTER); pad(item, 15);
            item.setOnClickListener(v -> actions[n].run());
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        setContentView(root);
    }

    private void showHome() { showSongs(); }

    private void showSongs() {
        base("Find your song", "Chords, lyrics, and tools for every practice session.");
        EditText search = new EditText(this);
        search.setSingleLine(true); search.setHint("Search song or artist");
        search.setHintTextColor(0xff738196); search.setTextColor(Color.WHITE);
        search.setPadding(16, 12, 16, 12); search.setBackground(shape(panel, 18));
        body.addView(search);
        TextView note = text("SONG LIBRARY", 11, green, true);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2); np.topMargin=22;
        body.addView(note, np);
        TextView empty = text("Search the catalog to find lyrics and chords. Saved songs will be available offline.", 15, 0xffc3cede, false);
        empty.setGravity(Gravity.CENTER); pad(empty, 24);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, 0, 1); ep.topMargin=8;
        empty.setBackground(shape(panel, 20)); body.addView(empty, ep);
        LinearLayout controls = row();
        TextView minus = button("−", blue, () -> { transpose--; Toast.makeText(this, "Transpose: " + transpose, Toast.LENGTH_SHORT).show(); });
        TextView plus = button("+", green, () -> { transpose++; Toast.makeText(this, "Transpose: " + transpose, Toast.LENGTH_SHORT).show(); });
        controls.addView(minus, new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(plus, new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1,-2); cp.topMargin=12; body.addView(controls,cp);
    }

    private void showRemote() {
        base("G3n Remote", "Live control layout for Zoom G3n over USB OTG.");
        TextView status = text("●  PEDAL NOT CONNECTED", 12, 0xffffbd69, true);
        pad(status, 14); status.setBackground(shape(panel, 18)); body.addView(status);
        LinearLayout banks = row();
        banks.setGravity(Gravity.CENTER);
        TextView prev = button("‹", blue, () -> {});
        TextView bank = text("BANK  01 / 50", 18, Color.WHITE, true);
        bank.setGravity(Gravity.CENTER);
        TextView next = button("›", blue, () -> {});
        banks.addView(prev); banks.addView(bank, new LinearLayout.LayoutParams(0,-2,1)); banks.addView(next);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1,-2); bp.topMargin=18; body.addView(banks,bp);
        for (int i=1;i<=3;i++) {
            TextView patch = text("PATCH 0"+i+"     —     EMPTY", 14, 0xffd7e2ee, true);
            pad(patch, 18); patch.setBackground(shape(panel, 18));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2); p.topMargin=10; body.addView(patch,p);
        }
        TextView info = text("USB MIDI engine integration is the next development step. The original pedal APK/source protocol still needs to be recovered and tested before live control can be claimed.", 12, 0xff9baabd, false);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1,-2); ip.topMargin=20; body.addView(info,ip);
    }

    private void showPerformance() {
        base("Performance mode", "Keep your setlist and pedal control together.");
        TextView card = text("NOW PLAYING\n\nChoose a song from your library to show fullscreen lyrics and chords here.", 17, Color.WHITE, true);
        card.setGravity(Gravity.CENTER); pad(card, 24); card.setBackground(shape(panel, 20));
        body.addView(card, new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls = row();
        controls.addView(button("PREVIOUS", blue, () -> {}), new LinearLayout.LayoutParams(0,-2,1));
        controls.addView(button("NEXT PATCH", green, () -> {}), new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1,-2); cp.topMargin=12; body.addView(controls,cp);
    }
}
