package lab.tvmedia;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders a collage "photo wall" of up to nine bitmaps with varied cell sizes,
 * rounded corners, captions and an entrance animation.
 */
public final class PhotoWallView extends View {
    private static final float[] COLUMN_WEIGHTS = {1.22f, 0.92f, 1.08f, 0.86f, 1.16f};
    private static final int MAX_PHOTOS = 9;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint backPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF cell = new RectF();
    private final RectF chip = new RectF();
    private final Rect source = new Rect();
    private final Rect destination = new Rect();
    private final float density;
    private String title = "";
    private List<Bitmap> bitmaps = new ArrayList<>();
    private List<String> captions = new ArrayList<>();

    public PhotoWallView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        backPaint.setColor(Color.parseColor("#151B25"));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(2));
        strokePaint.setColor(Color.parseColor("#3A4C64"));
        titlePaint.setColor(Color.parseColor("#F3F7FC"));
        titlePaint.setFakeBoldText(true);
        titlePaint.setTextSize(dp(28));
        captionPaint.setColor(Color.parseColor("#E8EEF6"));
        captionPaint.setTextSize(dp(13));
        chipPaint.setColor(Color.parseColor("#B4070B12"));
        setAlpha(0f);
        setScaleX(0.97f);
        setScaleY(0.97f);
    }

    public void setPhotos(String wallTitle, List<Bitmap> photos, List<String> photoCaptions) {
        title = wallTitle == null ? "" : wallTitle;
        bitmaps = new ArrayList<>(photos);
        captions = photoCaptions == null ? new ArrayList<>() : new ArrayList<>(photoCaptions);
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420).start();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmaps.isEmpty()) return;
        float pad = dp(34);
        canvas.drawText(title, pad, pad + titlePaint.getTextSize(), titlePaint);
        float gap = dp(12);
        float areaLeft = pad;
        float areaTop = pad + titlePaint.getTextSize() + dp(30);
        float areaRight = getWidth() - pad;
        float areaBottom = getHeight() - pad;
        if (areaRight <= areaLeft || areaBottom <= areaTop) return;

        int count = Math.min(bitmaps.size(), MAX_PHOTOS);
        int rows = count <= 3 ? 1 : count <= 6 ? 2 : 3;
        float[] rowWeights = rows == 1 ? new float[]{1f}
                : rows == 2 ? new float[]{0.56f, 0.44f}
                : new float[]{0.37f, 0.34f, 0.29f};
        int perRow = count / rows;
        int extra = count % rows;
        float totalHeight = areaBottom - areaTop - gap * (rows - 1);
        float top = areaTop;
        int index = 0;
        for (int r = 0; r < rows; r++) {
            int inRow = perRow + (r < extra ? 1 : 0);
            if (inRow <= 0) continue;
            float rowHeight = totalHeight * rowWeights[r];
            float weightSum = 0f;
            for (int c = 0; c < inRow; c++) weightSum += COLUMN_WEIGHTS[(r + c) % COLUMN_WEIGHTS.length];
            float available = areaRight - areaLeft - gap * (inRow - 1);
            float left = areaLeft;
            for (int c = 0; c < inRow && index < count; c++, index++) {
                float width = available * COLUMN_WEIGHTS[(r + c) % COLUMN_WEIGHTS.length] / weightSum;
                cell.set(left, top, left + width, top + rowHeight);
                drawCell(canvas, index);
                left += width + gap;
            }
            top += rowHeight + gap;
        }
    }

    private void drawCell(Canvas canvas, int index) {
        Bitmap bitmap = bitmaps.get(index);
        if (bitmap == null || bitmap.isRecycled()) return;
        float radius = dp(16);
        clip.reset();
        clip.addRoundRect(cell, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(cell, backPaint);
        float cellRatio = cell.width() / cell.height();
        float bitmapRatio = (float) bitmap.getWidth() / bitmap.getHeight();
        if (bitmapRatio > cellRatio) {
            int cropWidth = Math.max(1, Math.round(bitmap.getHeight() * cellRatio));
            int x = (bitmap.getWidth() - cropWidth) / 2;
            source.set(x, 0, x + cropWidth, bitmap.getHeight());
        } else {
            int cropHeight = Math.max(1, Math.round(bitmap.getWidth() / cellRatio));
            int y = (bitmap.getHeight() - cropHeight) / 2;
            source.set(0, y, bitmap.getWidth(), y + cropHeight);
        }
        destination.set(Math.round(cell.left), Math.round(cell.top), Math.round(cell.right), Math.round(cell.bottom));
        canvas.drawBitmap(bitmap, source, destination, bitmapPaint);
        String caption = index < captions.size() ? captions.get(index) : null;
        if (caption != null && !caption.isEmpty()) {
            float inset = dp(10);
            float chipBottom = cell.bottom - inset;
            float chipTop = chipBottom - dp(30);
            chip.set(cell.left + inset, chipTop,
                    cell.left + inset + captionPaint.measureText(caption) + dp(20), chipBottom);
            canvas.drawRoundRect(chip, dp(9), dp(9), chipPaint);
            canvas.drawText(caption, chip.left + dp(10), chipBottom - dp(9), captionPaint);
        }
        canvas.restore();
        canvas.drawRoundRect(cell, radius, radius, strokePaint);
    }

    private float dp(float value) {
        return value * density;
    }
}
