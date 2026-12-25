package lab.tvmedia;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

/**
 * Full-screen Ken Burns slideshow: each photo slowly scales/drifts while it is
 * shown, then cross-fades into the next. Photos are decoded lazily one by one.
 */
public final class KenBurnsStage extends FrameLayout {
    public static final long SHOW_MILLIS = 7000;

    private final ImageLoader loader;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView back;
    private final ImageView front;
    private final TextView caption;
    private final float density;
    private final Runnable advance = this::showNext;
    private List<MediaEntry> photos = new ArrayList<>();
    private List<String> captions = new ArrayList<>();
    private int index = -1;
    private int failures;
    private boolean running;
    private Future<?> load;

    public KenBurnsStage(Context context, ImageLoader imageLoader) {
        super(context);
        loader = imageLoader;
        density = context.getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);
        back = new ImageView(context);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(back, new LayoutParams(-1, -1));
        front = new ImageView(context);
        front.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(front, new LayoutParams(-1, -1));
        caption = new TextView(context);
        caption.setTextColor(Color.rgb(232, 238, 246));
        caption.setTextSize(14);
        caption.setTypeface(null, Typeface.BOLD);
        caption.setBackgroundResource(R.drawable.bg_tag);
        caption.setPadding(Math.round(density * 16), Math.round(density * 8),
                Math.round(density * 16), Math.round(density * 8));
        LayoutParams captionLayout = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        captionLayout.bottomMargin = Math.round(density * 30);
        addView(caption, captionLayout);
        setFocusable(true);
    }

    public void start(List<MediaEntry> items, List<String> itemCaptions) {
        photos = new ArrayList<>(items);
        captions = itemCaptions == null ? new ArrayList<>() : new ArrayList<>(itemCaptions);
        index = -1;
        failures = 0;
        running = true;
        front.setImageDrawable(null);
        back.setImageDrawable(null);
        caption.setText(R.string.loading);
        showNext();
    }

    public void resume() {
        if (!running && !photos.isEmpty()) {
            running = true;
            showNext();
        }
    }

    public void stop() {
        running = false;
        main.removeCallbacks(advance);
        if (load != null) {
            load.cancel(true);
            load = null;
        }
        front.animate().cancel();
    }

    private void showNext() {
        main.removeCallbacks(advance);
        if (!running || photos.isEmpty()) return;
        index = (index + 1) % photos.size();
        MediaEntry entry = photos.get(index);
        load = loader.load(entry.location, 1280, 720, false, bitmap -> {
            if (!running) return;
            if (bitmap == null) {
                failures++;
                if (failures >= photos.size()) {
                    running = false;
                    caption.setText(R.string.ai_images_failed);
                    return;
                }
                main.post(advance);
                return;
            }
            failures = 0;
            front.animate().cancel();
            back.setImageDrawable(front.getDrawable());
            back.setScaleX(front.getScaleX());
            back.setScaleY(front.getScaleY());
            back.setTranslationX(front.getTranslationX());
            back.setTranslationY(front.getTranslationY());
            back.setAlpha(1f);
            front.setImageBitmap(bitmap);
            front.setAlpha(0f);
            front.setScaleX(1.02f);
            front.setScaleY(1.02f);
            float drift = density * 26 * (index % 2 == 0 ? 1 : -1);
            front.setTranslationX(-drift / 2f);
            front.setTranslationY(density * 10);
            front.animate().alpha(1f).scaleX(1.14f).scaleY(1.14f)
                    .translationX(drift / 2f).translationY(-density * 10)
                    .setDuration(SHOW_MILLIS).start();
            String text = index < captions.size() ? captions.get(index) : null;
            caption.setText(text == null || text.isEmpty() ? entry.name : text);
            if (running) main.postDelayed(advance, SHOW_MILLIS);
        });
    }
}
