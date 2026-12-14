package app.alamos.expense;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

/** The synthetic expense data that the Mercury fixture and the Photos fixture share. */
public final class Receipts {
    public static final String[] NAMES = {"Lyft", "Blue Bottle Coffee", "Grand Hotel", "Shell", "Bistro Nord"};
    public static final String[] DATES = {"Nov 23", "Nov 24", "Nov 25", "Nov 26", "Nov 26"};
    public static final String[] AMOUNTS = {"$18.40", "$6.75", "$212.00", "$54.20", "$96.35"};

    /** The picture of each row. The last row has no picture. */
    public static final String[] PICTURES = {"IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg", "IMG_4.jpg", null};

    public static final int PICTURE_COUNT = 4;

    private static final String[][] LINES = {
        {"LYFT", "Nov 23, 2026", "Ride 18.40", "TOTAL $18.40"},
        {"BLUE BOTTLE COFFEE", "Nov 24, 2026", "Latte 5.75", "Tax 1.00", "TOTAL $6.75"},
        {"GRAND HOTEL", "Nov 25, 2026", "Room 200.00", "Tax 12.00", "TOTAL $212.00"},
        {"SHELL", "Nov 26, 2026", "Fuel 54.20", "TOTAL $54.20"},
    };

    private Receipts() {}

    /** The written lines of a picture, in the order that they appear. */
    public static String[] lines(int picture) {
        return LINES[picture].clone();
    }

    /** Draw one receipt on white paper, sized to the view that shows it. */
    public static Bitmap draw(int width, int height, int picture) {
        Bitmap paper = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(paper);
        canvas.drawColor(Color.WHITE);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(Color.BLACK);
        ink.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        ink.setTextSize(height / 22f);
        String[] lines = LINES[picture];
        float lineHeight = height / (lines.length + 1.6f);
        float top = lineHeight;
        for (String line : lines) {
            canvas.drawText(line, width / 20f, top, ink);
            top += lineHeight;
        }
        return paper;
    }
}
