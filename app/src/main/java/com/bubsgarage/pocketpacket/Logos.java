package com.bubsgarage.pocketpacket;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.util.HashMap;

/**
 * The HRL logo and badge, recoloured from the current theme (never shown in their
 * original white/red/orange/yellow). Each artwork colour maps to a theme role.
 */
final class Logos {

    // original artwork colours -> theme roles
    private static final int[] REF = {0xFFFFFF, 0xE8452C, 0xF28C28, 0xF5C518, 0xBDBDBD};
    private static final int[] ROLE = {HrlTheme.HOT, HrlTheme.LOGO3, HrlTheme.LOGO2, HrlTheme.LOGO1, HrlTheme.SUB};

    private static Bitmap logoSrc, badgeSrc, logo, badge;
    private static String tintedFor;

    static synchronized void load(Context c) {
        if (logoSrc != null) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        logoSrc = BitmapFactory.decodeResource(c.getResources(), R.drawable.hrl_logo, o);
        badgeSrc = BitmapFactory.decodeResource(c.getResources(), R.drawable.hrl_badge, o);
    }

    static synchronized Bitmap logo(HrlTheme t) {
        retint(t);
        return logo;
    }

    static synchronized Bitmap badge(HrlTheme t) {
        retint(t);
        return badge;
    }

    private static void retint(HrlTheme t) {
        if (t.name.equals(tintedFor) || logoSrc == null) return;
        logo = tint(logoSrc, t);
        badge = tint(badgeSrc, t);
        tintedFor = t.name;
    }

    private static int nearest(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        int best = 0;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < REF.length; i++) {
            int dr = r - ((REF[i] >> 16) & 0xFF), dg = g - ((REF[i] >> 8) & 0xFF), db = b - (REF[i] & 0xFF);
            long d = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private static Bitmap tint(Bitmap src, HrlTheme t) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        HashMap<Integer, Integer> cache = new HashMap<>();
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = p >>> 24;
            if (a == 0) continue;
            int rgb = p & 0xFFFFFF;
            Integer m = cache.get(rgb);
            if (m == null) {
                m = t.color(ROLE[nearest(rgb)]) & 0xFFFFFF;
                cache.put(rgb, m);
            }
            px[i] = (a << 24) | m;
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }
}
