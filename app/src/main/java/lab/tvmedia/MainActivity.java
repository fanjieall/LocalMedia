package lab.tvmedia;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public final class MainActivity extends Activity {
    private static final int TREE_REQUEST = 10;
    private static final int IMAGE_PERMISSION_REQUEST = 11;
    private static final int DELETE_REQUEST = 12;
    private static final int MOVE_TREE_REQUEST = 14;
    private static final int AI_CANDIDATE_LIMIT = 60;
    private static final int AI_WALL_LIMIT = 9;
    private static final int AI_SHOW_LIMIT = 16;
    private static final int AI_SAMPLE_LIMIT = 4;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService storage = Executors.newSingleThreadExecutor();
    private final Deque<Frame> parents = new ArrayDeque<>();
    private final List<MediaEntry> categories = new ArrayList<>();
    private List<MediaEntry> entries = new ArrayList<>();
    private final List<MediaEntry> images = new ArrayList<>();
    private MediaRepository repository;
    private ImageLoader loader;
    private MetadataStore meta;
    private LibraryScanner scanner;
    private ContentObserver libraryObserver;
    private MediaRepository.Source source;
    private ImageIndex index;
    private FrameLayout root;
    private LinearLayout browser;
    private LinearLayout categoryViews;
    private GridView grid;
    private TextView sourceText;
    private LinearLayout welcome;
    private TextView heading;
    private TextView count;
    private TextView status;
    private TextView sidebarHint;
    private Button refresh;
    private ScrollView aiPanel;
    private TextView aiStatus;
    private LinearLayout aiPreview;
    private Button aiFirstAction;
    private boolean aiSelected;
    private List<MediaEntry> aiCandidates = new ArrayList<>();
    private List<MediaEntry> aiPicked = new ArrayList<>();
    private final Map<String, String> aiCaptions = new LinkedHashMap<>();
    private String aiTitle;
    private int aiEpoch;
    private boolean favoritesSelected;
    private boolean searchSelected;
    private String lastSearchQuery;
    private View aiRowView;
    private View favoritesRowView;
    private View searchRowView;
    private final Map<String, String> titleOverrides = new LinkedHashMap<>();
    private final Map<String, String> tagOverrides = new LinkedHashMap<>();
    private MediaEntry pendingDeleteEntry;
    private MediaEntry pendingMoveEntry;
    private final Set<String> selectedLocations = new LinkedHashSet<>();
    private boolean selectionMode;
    private List<MediaEntry> browseEntries;
    private FrameLayout aiShow;
    private KenBurnsStage kenBurns;
    private MediaEntry selectedCategory;
    private String currentLocation;
    private String currentTitle;
    private int loadEpoch;
    private int pictureEpoch;
    private boolean loadingSource;
    private Future<?> pictureRequest;
    private FrameLayout viewer;
    private ImageView picture;
    private TextView pictureHeading;
    private TextView pictureNote;
    private LinearLayout controls;
    private Button slideshowButton;
    private int currentImage;
    private boolean slideshow;
    private boolean foreground;
    private FrameLayout videoViewer;
    private VideoView videoSurface;
    private View videoStage;
    private TextView videoStatus;
    private LinearLayout videoControls;
    private Button videoPlayButton;
    private Button rewindButton;
    private Button forwardButton;
    private String currentVideoLocation;
    private boolean videoPrepared;
    private boolean videoSeekable;
    private boolean videoEnded;
    private boolean videoFailed;
    private final List<MediaEntry> videoQueue = new ArrayList<>();
    private int videoQueueIndex;
    private int videoLoopMode = PlaybackRules.LOOP_OFF;
    private long videoResumeMillis;
    private long videoLastSaveMs;
    private TextView videoHeadingView;
    private Button videoPrevButton;
    private Button videoNextButton;
    private Button videoLoopButton;
    private final Runnable slideTick = () -> {
        if (slideshow && viewer != null && foreground) {
            showImage(BrowserRules.imageIndex(currentImage, 1, images.size(), true));
        }
    };
    private final Runnable videoProgressTick = new Runnable() {
        @Override public void run() {
            if (videoViewer == null) return;
            updateVideoStatus();
            if (videoPrepared && !videoEnded && !videoFailed && foreground) {
                if (videoSurface != null && videoSurface.isPlaying()
                        && System.currentTimeMillis() - videoLastSaveMs >= PlaybackRules.SAVE_INTERVAL_MILLIS) {
                    saveVideoProgress();
                }
                main.postDelayed(this, 500);
            }
        }
    };
    private final Runnable videoControlsAutoHide = () -> {
        if (videoControls != null && videoControls.getVisibility() == View.VISIBLE
                && videoSurface != null && videoSurface.isPlaying()
                && videoPrepared && !videoEnded && !videoFailed && foreground) {
            hideVideoControls();
        }
    };

    private static final class Frame {
        final String location;
        final String title;
        final String focus;
        Frame(String location, String title, String focus) {
            this.location = location;
            this.title = title;
            this.focus = focus;
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        repository = new MediaRepository(this);
        loader = new ImageLoader(getContentResolver());
        meta = new MetadataStore(this);
        scanner = new LibraryScanner(repository, meta, storage, main, (scope, items, removed) -> {
            refreshOverrides();
            if (grid != null && grid.getAdapter() != null) ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        });
        libraryObserver = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) {
                if (scanner != null) scanner.scheduleNow();
            }
        };
        getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, libraryObserver);
        getContentResolver().registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, libraryObserver);
        buildBrowser();
        videoLoopMode = getPreferences(MODE_PRIVATE).getInt("loop", PlaybackRules.LOOP_OFF);
        String savedTree = getPreferences(MODE_PRIVATE).getString("tree", null);
        if (savedTree != null) {
            Uri tree = Uri.parse(savedTree);
            boolean readable = getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(permission -> permission.isReadPermission() && permission.getUri().equals(tree));
            if (readable && DocumentsContract.isTreeUri(tree)) {
                loadSource(MediaRepository.Source.tree(getString(R.string.authorized_directory), tree));
            }
        }
    }

    private void buildBrowser() {
        root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.bg_screen);
        LinearLayout page = column();
        browser = page;
        page.setPadding(dp(32), dp(22), dp(32), dp(16));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text(27);
        brand.setTypeface(null, Typeface.BOLD);
        brand.setText(R.string.brand_title);
        brand.setTextColor(Color.rgb(243, 247, 252));
        brand.setLetterSpacing(0.04f);
        brand.setPadding(0, 0, dp(16), 0);
        bar.addView(brand);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        addPill(bar, button(R.string.library, this::authorizeLibrary));
        addPill(bar, button(R.string.choose_source, this::chooseLibrarySource));
        refresh = button(R.string.refresh, () -> {
            if (source != null) loadSource(source);
            else status.setText(R.string.initial_hint);
        });
        addPill(bar, refresh);
        page.addView(bar);

        LinearLayout body = row();
        LinearLayout.LayoutParams bodyLayout = new LinearLayout.LayoutParams(-1, 0, 1f);
        bodyLayout.topMargin = dp(18);
        page.addView(body, bodyLayout);

        LinearLayout sidebar = column();
        sidebar.setBackgroundResource(R.drawable.bg_sidebar);
        sidebar.setClipToOutline(true);
        sidebar.setPadding(dp(10), dp(16), dp(10), dp(12));
        body.addView(sidebar, new LinearLayout.LayoutParams(0, -1, 0.225f));

        TextView categoryHeader = text(13);
        categoryHeader.setText(R.string.category_header);
        categoryHeader.setTextColor(Color.rgb(141, 155, 174));
        categoryHeader.setLetterSpacing(0.08f);
        categoryHeader.setPadding(dp(14), 0, 0, dp(10));
        sidebar.addView(categoryHeader);

        ScrollView categoryScroll = new ScrollView(this);
        categoryScroll.setVerticalScrollBarEnabled(false);
        LinearLayout categoryList = column();
        categoryViews = column();
        categoryList.addView(categoryViews);
        sidebarHint = text(13);
        sidebarHint.setText(R.string.category_empty);
        sidebarHint.setTextColor(Color.rgb(111, 124, 142));
        sidebarHint.setPadding(dp(14), dp(8), dp(4), dp(4));
        categoryList.addView(sidebarHint);
        categoryScroll.addView(categoryList);
        sidebar.addView(categoryScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(34, 44, 58));
        LinearLayout.LayoutParams dividerLayout = new LinearLayout.LayoutParams(-1, dp(1));
        dividerLayout.topMargin = dp(10);
        dividerLayout.bottomMargin = dp(12);
        sidebar.addView(divider, dividerLayout);

        sidebar.addView(sidebarAction(R.string.choose_media_directory, this::chooseTree));

        TextView caption = text(11);
        caption.setText(R.string.sidebar_caption);
        caption.setTextColor(Color.rgb(106, 119, 137));
        caption.setPadding(dp(14), dp(9), dp(4), 0);
        sidebar.addView(caption);

        LinearLayout content = column();
        content.setPadding(dp(26), dp(4), 0, 0);
        body.addView(content, new LinearLayout.LayoutParams(0, -1, 0.775f));

        sourceText = text(13);
        sourceText.setTextColor(Color.rgb(125, 140, 160));
        sourceText.setLetterSpacing(0.02f);
        sourceText.setVisibility(View.GONE);
        content.addView(sourceText);

        LinearLayout headingRow = row();
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        headingRow.setPadding(0, dp(2), 0, 0);
        heading = text(28);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setText(R.string.empty_heading);
        heading.setTextColor(Color.rgb(243, 247, 252));
        heading.setLetterSpacing(0.01f);
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        headingRow.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        count = text(14);
        count.setTextColor(Color.rgb(147, 161, 179));
        headingRow.addView(count);
        content.addView(headingRow);

        status = text(13);
        status.setText(R.string.initial_hint);
        status.setTextColor(Color.rgb(133, 148, 168));
        status.setLineSpacing(0, 1.18f);
        status.setPadding(0, dp(6), 0, dp(12));
        content.addView(status);

        FrameLayout contentBody = new FrameLayout(this);
        content.addView(contentBody, new LinearLayout.LayoutParams(-1, 0, 1f));

        grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(14));
        grid.setVerticalSpacing(dp(14));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(R.drawable.focus_card);
        grid.setDrawSelectorOnTop(true);
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(4), dp(4), dp(4), dp(4));
        grid.setAdapter(new Cards());
        grid.setOnItemClickListener((parent, view, position, itemId) -> {
            if (selectionMode) toggleSelection(position);
            else openEntry(position);
        });
        grid.setOnItemLongClickListener((parent, view, position, itemId) -> {
            if (selectionMode) return false;
            showItemActions(position);
            return true;
        });
        grid.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN || entries.isEmpty()) return false;
            if (keyCode == KeyEvent.KEYCODE_MENU) {
                showItemActions(grid.getSelectedItemPosition());
                return true;
            }
            int position = Math.max(0, grid.getSelectedItemPosition());
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && position % 3 == 0) {
                focusCategory();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && (position % 3 == 2 || position == entries.size() - 1)) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && position + 3 >= entries.size()) return true;
            return false;
        });
        grid.setVisibility(View.GONE);
        contentBody.addView(grid, new FrameLayout.LayoutParams(-1, -1));

        welcome = buildWelcome();
        contentBody.addView(welcome, new FrameLayout.LayoutParams(dp(540), -2, Gravity.CENTER));

        aiPanel = buildAiPanel();
        contentBody.addView(aiPanel, new FrameLayout.LayoutParams(-1, -1));

        TextView hint = text(13);
        hint.setText(R.string.remote_hint);
        hint.setTextColor(Color.rgb(116, 130, 150));
        hint.setLetterSpacing(0.02f);
        hint.setPadding(0, dp(12), 0, 0);
        page.addView(hint);
        renderCategories();
        setContentView(root);
    }

    private LinearLayout buildWelcome() {
        LinearLayout card = column();
        card.setBackgroundResource(R.drawable.bg_welcome);
        card.setClipToOutline(true);
        card.setPadding(dp(28), dp(24), dp(28), dp(26));
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.placeholder_image);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundResource(R.drawable.bg_thumb);
        art.setClipToOutline(true);
        card.addView(art, new LinearLayout.LayoutParams(-1, dp(118)));
        TextView title = text(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setText(R.string.welcome_title);
        title.setTextColor(Color.rgb(243, 247, 252));
        title.setPadding(0, dp(18), 0, 0);
        card.addView(title);
        TextView body = text(14);
        body.setText(R.string.welcome_body);
        body.setTextColor(Color.rgb(160, 173, 191));
        body.setLineSpacing(0, 1.22f);
        body.setPadding(0, dp(8), 0, 0);
        card.addView(body);
        LinearLayout tags = row();
        tags.setPadding(0, dp(16), 0, 0);
        tags.addView(tag(R.string.tag_folders));
        tags.addView(tag(R.string.tag_media));
        tags.addView(tag(R.string.tag_remote));
        card.addView(tags);
        return card;
    }

    private TextView tag(int label) {
        TextView view = text(12);
        view.setText(label);
        view.setTextColor(Color.rgb(173, 187, 205));
        view.setBackgroundResource(R.drawable.bg_tag);
        view.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.rightMargin = dp(8);
        view.setLayoutParams(params);
        return view;
    }

    private ScrollView buildAiPanel() {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVisibility(View.GONE);
        LinearLayout panel = column();
        panel.setBackgroundResource(R.drawable.bg_welcome);
        panel.setClipToOutline(true);
        panel.setPadding(dp(28), dp(24), dp(28), dp(24));
        TextView intro = text(14);
        intro.setText(R.string.ai_panel_hint);
        intro.setTextColor(Color.rgb(160, 173, 191));
        intro.setLineSpacing(0, 1.22f);
        panel.addView(intro);
        aiPreview = row();
        aiPreview.setPadding(0, dp(14), 0, 0);
        panel.addView(aiPreview);
        LinearLayout primary = row();
        primary.setPadding(0, dp(18), 0, 0);
        aiFirstAction = button(R.string.ai_wall, () -> generateFromCandidates(true));
        addAction(primary, aiFirstAction);
        addAction(primary, button(R.string.ai_show, () -> generateFromCandidates(false)));
        addAction(primary, button(R.string.ai_pick_photos, this::startSelection));
        panel.addView(primary);
        LinearLayout secondary = row();
        secondary.setPadding(0, dp(12), 0, 0);
        addAction(secondary, button(R.string.ai_smart_pick, this::aiSmartPick));
        addAction(secondary, button(R.string.ai_key_config, this::configureApiKey));
        panel.addView(secondary);
        aiStatus = text(13);
        aiStatus.setTextColor(Color.rgb(133, 148, 168));
        aiStatus.setLineSpacing(0, 1.2f);
        aiStatus.setPadding(0, dp(16), 0, 0);
        panel.addView(aiStatus);
        scroll.addView(panel);
        return scroll;
    }

    private void renderAiPreview() {
        aiPreview.removeAllViews();
        for (int position = 0; position < Math.min(6, aiCandidates.size()); position++) {
            MediaEntry entry = aiCandidates.get(position);
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackgroundResource(R.drawable.bg_thumb);
            thumb.setClipToOutline(true);
            thumb.setImageResource(R.drawable.placeholder_image);
            thumb.setContentDescription(entry.name);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(96), dp(60));
            params.rightMargin = dp(10);
            aiPreview.addView(thumb, params);
            loader.load(entry.location, 192, 120, true, bitmap -> {
                if (!isDestroyed() && bitmap != null) thumb.setImageBitmap(bitmap);
            });
        }
    }

    private void addPill(LinearLayout bar, Button pill) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = dp(10);
        bar.addView(pill, params);
    }

    private void addAction(LinearLayout parent, Button action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        if (parent.getChildCount() > 0) params.leftMargin = dp(10);
        parent.addView(action, params);
    }

    private LinearLayout sidebarAction(int label, Runnable action) {
        LinearLayout wrapper = row();
        wrapper.setGravity(Gravity.CENTER_VERTICAL);
        wrapper.setBackgroundResource(R.drawable.bg_sidebar_action);
        wrapper.setClipToOutline(true);
        wrapper.setFocusable(true);
        wrapper.setFocusableInTouchMode(true);
        wrapper.setClickable(true);
        wrapper.setPadding(dp(12), dp(11), dp(12), dp(11));
        TextView text = text(16);
        text.setTypeface(null, Typeface.BOLD);
        text.setText(label);
        text.setTextColor(getColorStateList(R.color.category_text));
        wrapper.addView(text);
        wrapper.setOnClickListener(view -> action.run());
        wrapper.setOnFocusChangeListener((view, hasFocus) -> view.animate()
                .scaleX(hasFocus ? 1.03f : 1f).scaleY(hasFocus ? 1.03f : 1f).setDuration(120).start());
        return wrapper;
    }

    private void authorizeLibrary() {
        new AlertDialog.Builder(this).setMessage(R.string.library_explanation)
                .setPositiveButton(R.string.authorize, (dialog, which) -> requestPermissions(new String[]{
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}, IMAGE_PERMISSION_REQUEST))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private boolean hasImageAccess() {
        return checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasVideoAccess() {
        return checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasLibraryAccess() {
        return hasImageAccess() || hasVideoAccess();
    }

    private void chooseLibrarySource() {
        if (!hasLibraryAccess()) {
            status.setText(R.string.permission_denied);
            return;
        }
        try {
            List<MediaRepository.Source> sources = repository.librarySources();
            if (sources.isEmpty()) {
                status.setText(R.string.no_sources);
                return;
            }
            String[] labels = sources.stream().map(candidate -> candidate.label).toArray(String[]::new);
            new AlertDialog.Builder(this).setTitle(R.string.choose_source)
                    .setItems(labels, (dialog, which) -> loadSource(sources.get(which))).show();
        } catch (RuntimeException failure) {
            status.setText(R.string.read_failed);
        }
    }

    private void chooseTree() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        ResolveInfo resolved = getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (resolved == null || resolved.activityInfo == null
                || ("com.android.tv.frameworkpackagestubs".equals(resolved.activityInfo.packageName)
                && resolved.activityInfo.name.contains("DocumentsStub"))) {
            status.setText(R.string.picker_unavailable);
            return;
        }
        try {
            startActivityForResult(intent, TREE_REQUEST);
        } catch (ActivityNotFoundException | SecurityException failure) {
            status.setText(R.string.picker_unavailable);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == IMAGE_PERMISSION_REQUEST) {
            if (hasLibraryAccess()) chooseLibrarySource();
            else status.setText(R.string.permission_denied);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DELETE_REQUEST) { handleDeleteResult(resultCode); return; }
        if (requestCode == MOVE_TREE_REQUEST) { handleMoveTreeResult(resultCode, data); return; }
        if (requestCode != TREE_REQUEST) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            status.setText(R.string.selection_cancelled);
            return;
        }
        Uri tree = data.getData();
        try {
            if (!"content".equals(tree.getScheme()) || !DocumentsContract.isTreeUri(tree)
                    || (data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
                status.setText(R.string.selection_failed);
                return;
            }
            if ((data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
                int mode = Intent.FLAG_GRANT_READ_URI_PERMISSION;
                if ((data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
                    mode |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                }
                try {
                    getContentResolver().takePersistableUriPermission(tree, mode);
                } catch (SecurityException ignored) {
                    getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            }
            boolean persistent = (data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0;
            loadSource(MediaRepository.Source.tree(getString(R.string.authorized_directory), tree), () -> {
                if (persistent) getPreferences(MODE_PRIVATE).edit().putString("tree", tree.toString()).apply();
                else getPreferences(MODE_PRIVATE).edit().remove("tree").apply();
            });
        } catch (RuntimeException failure) {
            status.setText(R.string.selection_failed);
        }
    }

    private void editEntry(MediaEntry entry) {
        if (entry == null) return;
        if (entry.kind == MediaEntry.Kind.DIRECTORY) {
            Toast.makeText(this, R.string.rename_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        String key = keyOf(entry);
        if (key == null) return;
        MetadataStore.TitleOverride existing = meta.override(key);
        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setHint(R.string.edit_name_hint);
        nameInput.setText(existing != null && existing.customTitle != null && !existing.customTitle.isEmpty()
                ? existing.customTitle : entry.name);
        nameInput.setSelection(nameInput.getText().length());
        EditText tagsInput = new EditText(this);
        tagsInput.setSingleLine(true);
        tagsInput.setHint(R.string.edit_tags_hint);
        tagsInput.setText(existing != null && existing.tags != null ? existing.tags : "");
        LinearLayout form = column();
        form.setPadding(dp(20), dp(6), dp(20), 0);
        form.addView(nameInput);
        form.addView(tagsInput);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.edit_title)
                .setView(form)
                .setPositiveButton(R.string.edit_saved, (dialog, which) -> saveEdit(entry, key,
                        nameInput.getText().toString().trim(), tagsInput.getText().toString().trim()))
                .setNegativeButton(R.string.cancel, null);
        if (isMediaStoreEntry(entry)) builder.setMessage(R.string.edit_override_note);
        builder.show();
    }

    private void saveEdit(MediaEntry entry, String oldKey, String name, String tags) {
        if (isMediaStoreEntry(entry)) {
            meta.setOverride(oldKey, name.equals(entry.name) ? null : name, tags);
            refreshOverrides();
            Toast.makeText(this, R.string.edit_saved, Toast.LENGTH_SHORT).show();
            refreshCurrentList();
            return;
        }
        boolean renamed = !name.isEmpty() && !name.equals(entry.name);
        if (!renamed) {
            meta.setOverride(oldKey, null, tags);
            refreshOverrides();
            Toast.makeText(this, R.string.edit_saved, Toast.LENGTH_SHORT).show();
            refreshCurrentList();
            return;
        }
        storage.execute(() -> {
            boolean ok;
            String newKey = oldKey;
            try {
                Uri renamedUri = DocumentsContract.renameDocument(getContentResolver(), Uri.parse(entry.location), name);
                ok = renamedUri != null;
                if (ok) {
                    String derived = MetadataRules.keyForLocation(renamedUri.toString());
                    if (derived != null) newKey = derived;
                }
            } catch (Exception failure) {
                ok = false;
            }
            boolean success = ok;
            String targetKey = newKey;
            main.post(() -> {
                if (isDestroyed()) return;
                if (!success) {
                    Toast.makeText(this, R.string.rename_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                meta.migrateKey(oldKey, targetKey);
                meta.setOverride(targetKey, null, tags);
                refreshOverrides();
                Toast.makeText(this, R.string.edit_saved, Toast.LENGTH_SHORT).show();
                if (scanner != null) scanner.scheduleNow();
                refreshCurrentList();
            });
        });
    }

    private void deleteEntry(MediaEntry entry) {
        if (entry == null || entry.kind == MediaEntry.Kind.DIRECTORY) {
            Toast.makeText(this, R.string.delete_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        String key = keyOf(entry);
        if (key == null) return;
        if (isMediaStoreEntry(entry)) {
            try {
                IntentSender sender = MediaStore.createDeleteRequest(getContentResolver(),
                        java.util.Collections.singletonList(Uri.parse(entry.location))).getIntentSender();
                pendingDeleteEntry = entry;
                startIntentSenderForResult(sender, DELETE_REQUEST, null, 0, 0, 0);
            } catch (IntentSender.SendIntentException | RuntimeException failure) {
                Toast.makeText(this, R.string.delete_unsupported, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_confirm_message, displayWithTags(entry)))
                .setPositiveButton(R.string.action_delete, (dialog, which) ->
                        deleteDocument(entry, key, Uri.parse(entry.location)))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void deleteDocument(MediaEntry entry, String key, Uri uri) {
        storage.execute(() -> {
            boolean ok;
            try {
                ok = DocumentsContract.deleteDocument(getContentResolver(), uri);
            } catch (Exception failure) {
                ok = false;
            }
            boolean success = ok;
            main.post(() -> {
                if (isDestroyed()) return;
                if (!success) {
                    Toast.makeText(this, R.string.delete_unsupported, Toast.LENGTH_SHORT).show();
                    return;
                }
                meta.removeItem(key);
                refreshOverrides();
                Toast.makeText(this, R.string.delete_done, Toast.LENGTH_SHORT).show();
                if (scanner != null) scanner.scheduleNow();
                refreshCurrentList();
            });
        });
    }

    private void handleDeleteResult(int resultCode) {
        MediaEntry entry = pendingDeleteEntry;
        pendingDeleteEntry = null;
        if (resultCode != RESULT_OK || entry == null) {
            Toast.makeText(this, R.string.delete_cancelled, Toast.LENGTH_SHORT).show();
            return;
        }
        String key = keyOf(entry);
        if (key != null) meta.removeItem(key);
        refreshOverrides();
        Toast.makeText(this, R.string.delete_done, Toast.LENGTH_SHORT).show();
        if (scanner != null) scanner.scheduleNow();
        refreshCurrentList();
    }

    private void moveEntry(MediaEntry entry) {
        if (entry == null || entry.kind == MediaEntry.Kind.DIRECTORY || isMediaStoreEntry(entry)) {
            Toast.makeText(this, R.string.move_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        ResolveInfo resolved = getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (resolved == null || resolved.activityInfo == null
                || ("com.android.tv.frameworkpackagestubs".equals(resolved.activityInfo.packageName)
                && resolved.activityInfo.name.contains("DocumentsStub"))) {
            Toast.makeText(this, R.string.move_unsupported, Toast.LENGTH_SHORT).show();
            return;
        }
        pendingMoveEntry = entry;
        try {
            startActivityForResult(intent, MOVE_TREE_REQUEST);
        } catch (ActivityNotFoundException | SecurityException failure) {
            pendingMoveEntry = null;
            Toast.makeText(this, R.string.move_unsupported, Toast.LENGTH_SHORT).show();
        }
    }

    private void handleMoveTreeResult(int resultCode, Intent data) {
        MediaEntry entry = pendingMoveEntry;
        pendingMoveEntry = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null || entry == null) {
            Toast.makeText(this, R.string.move_cancelled, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri targetTree = data.getData();
        try {
            if (!"content".equals(targetTree.getScheme()) || !DocumentsContract.isTreeUri(targetTree)) {
                Toast.makeText(this, R.string.move_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            if ((data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
                int mode = Intent.FLAG_GRANT_READ_URI_PERMISSION;
                if ((data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
                    mode |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                }
                try {
                    getContentResolver().takePersistableUriPermission(targetTree, mode);
                } catch (SecurityException ignored) {
                    // a temporary grant is enough for this move
                }
            }
        } catch (RuntimeException failure) {
            Toast.makeText(this, R.string.move_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        moveDocument(entry, targetTree);
    }

    private void moveDocument(MediaEntry entry, Uri targetTree) {
        String oldKey = keyOf(entry);
        storage.execute(() -> {
            boolean ok;
            String newKey = oldKey;
            try {
                Uri sourceUri = Uri.parse(entry.location);
                String documentId = DocumentsContract.getDocumentId(sourceUri);
                int slash = documentId.lastIndexOf('/');
                String parentId = slash > 0 ? documentId.substring(0, slash)
                        : DocumentsContract.getTreeDocumentId(sourceUri);
                Uri sourceParent = DocumentsContract.buildDocumentUriUsingTree(sourceUri, parentId);
                String targetParentId = DocumentsContract.getTreeDocumentId(targetTree);
                Uri targetParent = DocumentsContract.buildDocumentUriUsingTree(targetTree, targetParentId);
                Uri moved = DocumentsContract.moveDocument(getContentResolver(), sourceUri, sourceParent, targetParent);
                ok = moved != null;
                if (ok) {
                    String derived = MetadataRules.keyForLocation(moved.toString());
                    if (derived != null) newKey = derived;
                }
            } catch (Exception failure) {
                ok = false;
            }
            boolean success = ok;
            String targetKey = newKey;
            main.post(() -> {
                if (isDestroyed()) return;
                if (!success) {
                    Toast.makeText(this, R.string.move_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (oldKey != null) meta.migrateKey(oldKey, targetKey);
                refreshOverrides();
                Toast.makeText(this, R.string.move_done, Toast.LENGTH_SHORT).show();
                if (scanner != null) scanner.scheduleNow();
                refreshCurrentList();
            });
        });
    }

    private void loadSource(MediaRepository.Source candidate) {
        loadSource(candidate, () -> { });
    }

    private void loadSource(MediaRepository.Source candidate, Runnable committed) {
        int request = ++loadEpoch;
        String previousRoot = source == null ? null : source.root;
        loadingSource = true;
        loader.clear();
        status.setText(R.string.loading);
        boolean includeImages = candidate.tree == null && hasImageAccess();
        boolean includeVideos = candidate.tree == null && hasVideoAccess();
        storage.execute(() -> {
            try {
                ImageIndex loadedIndex = candidate.tree == null ? repository.index(candidate, includeImages, includeVideos) : null;
                List<MediaEntry> loaded = repository.children(candidate, candidate.root, loadedIndex);
                main.post(() -> {
                    if (isDestroyed() || request != loadEpoch || viewer != null || videoViewer != null) return;
                    loadingSource = false;
                    if (candidate.tree == null && !hasLibraryAccess()) {
                        clearSource(R.string.permission_denied);
                        return;
                    }
                    committed.run();
                    source = candidate;
                    index = loadedIndex;
                    refreshOverrides();
                    if (scanner != null) scanner.schedule(candidate, includeImages, includeVideos);
                    boolean sameSource = candidate.root != null && candidate.root.equals(previousRoot);
                    parents.clear();
                    categories.clear();
                    categories.add(new MediaEntry(candidate.root, getString(R.string.current_directory), MediaEntry.Kind.DIRECTORY, null));
                    for (MediaEntry entry : loaded) if (entry.kind == MediaEntry.Kind.DIRECTORY) categories.add(entry);
                    selectedCategory = categories.get(0);
                    if (sameSource && currentLocation != null) {
                        for (MediaEntry category : categories) {
                            if (currentLocation.equals(category.location)) { selectedCategory = category; break; }
                        }
                    }
                    renderCategories();
                    if (sameSource && favoritesSelected) {
                        showFavorites();
                    } else if (sameSource && searchSelected && lastSearchQuery != null) {
                        runSearch(lastSearchQuery);
                    } else if (sameSource && currentLocation != null && !currentLocation.equals(candidate.root)) {
                        loadDirectory(currentLocation, currentTitle, null, () -> { });
                    } else {
                        applyDirectory(candidate.root, getString(R.string.current_directory), loaded, null);
                        focusCategory();
                    }
                });
            } catch (IOException | RuntimeException failure) {
                main.post(() -> {
                    if (!isDestroyed() && request == loadEpoch) {
                        loadingSource = false;
                        status.setText(R.string.read_failed);
                    }
                });
            }
        });
    }

    private void renderCategories() {
        categoryViews.removeAllViews();
        for (MediaEntry category : categories) {
            LinearLayout item = row();
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackgroundResource(R.drawable.bg_category);
            item.setClipToOutline(true);
            item.setFocusable(true);
            item.setFocusableInTouchMode(true);
            item.setClickable(true);
            item.setPadding(dp(10), 0, dp(10), 0);
            View accent = new View(this);
            accent.setBackgroundResource(R.drawable.bg_accent_bar);
            accent.setVisibility(View.INVISIBLE);
            LinearLayout.LayoutParams accentLayout = new LinearLayout.LayoutParams(dp(4), dp(28));
            accentLayout.rightMargin = dp(14);
            item.addView(accent, accentLayout);
            TextView label = text(17);
            label.setText(category.name);
            label.setTextColor(getColorStateList(R.color.category_text));
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            item.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
            item.setOnClickListener(view -> loadDirectory(category.location, category.name, null, () -> {
                selectedCategory = category;
                parents.clear();
                markSelectedCategory();
            }));
            item.setOnKeyListener((view, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (!entries.isEmpty()) {
                        grid.requestFocus();
                        grid.setSelection(Math.max(0, grid.getSelectedItemPosition()));
                    } else refresh.requestFocus();
                    return true;
                }
                return false;
            });
            item.setOnFocusChangeListener((view, hasFocus) -> view.animate()
                    .scaleX(hasFocus ? 1.03f : 1f).scaleY(hasFocus ? 1.03f : 1f).setDuration(120).start());
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, dp(58));
            layout.bottomMargin = dp(6);
            categoryViews.addView(item, layout);
        }
        aiRowView = buildAiRow();
        LinearLayout.LayoutParams aiLayout = new LinearLayout.LayoutParams(-1, dp(58));
        aiLayout.bottomMargin = dp(6);
        if (!categories.isEmpty()) aiLayout.topMargin = dp(10);
        categoryViews.addView(aiRowView, aiLayout);
        favoritesRowView = buildSimpleRow(R.string.favorite_category, R.string.favorite_row_tag, this::showFavorites);
        LinearLayout.LayoutParams favoriteLayout = new LinearLayout.LayoutParams(-1, dp(58));
        favoriteLayout.bottomMargin = dp(6);
        categoryViews.addView(favoritesRowView, favoriteLayout);
        searchRowView = buildSimpleRow(R.string.search_entry, 0, this::promptSearch);
        LinearLayout.LayoutParams searchLayout = new LinearLayout.LayoutParams(-1, dp(58));
        searchLayout.bottomMargin = dp(6);
        categoryViews.addView(searchRowView, searchLayout);
        markSelectedCategory();
    }

    private LinearLayout buildAiRow() {
        LinearLayout item = row();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackgroundResource(R.drawable.bg_category);
        item.setClipToOutline(true);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(dp(10), 0, dp(10), 0);
        View accent = new View(this);
        accent.setBackgroundResource(R.drawable.bg_accent_bar);
        accent.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams accentLayout = new LinearLayout.LayoutParams(dp(4), dp(28));
        accentLayout.rightMargin = dp(14);
        item.addView(accent, accentLayout);
        TextView label = text(17);
        label.setText(R.string.ai_category);
        label.setTextColor(getColorStateList(R.color.category_text));
        label.setSingleLine(true);
        item.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView badge = text(11);
        badge.setText(R.string.ai_row_tag);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(Color.rgb(143, 216, 250));
        badge.setBackgroundResource(R.drawable.bg_tag);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        item.addView(badge);
        item.setOnClickListener(view -> showAiPanel());
        item.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                focusForRemote(aiFirstAction);
                return true;
            }
            return false;
        });
        item.setOnFocusChangeListener((view, hasFocus) -> view.animate()
                .scaleX(hasFocus ? 1.03f : 1f).scaleY(hasFocus ? 1.03f : 1f).setDuration(120).start());
        return item;
    }

    private LinearLayout buildSimpleRow(int labelRes, int badgeRes, Runnable action) {
        LinearLayout item = row();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackgroundResource(R.drawable.bg_category);
        item.setClipToOutline(true);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(dp(10), 0, dp(10), 0);
        View accent = new View(this);
        accent.setBackgroundResource(R.drawable.bg_accent_bar);
        accent.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams accentLayout = new LinearLayout.LayoutParams(dp(4), dp(28));
        accentLayout.rightMargin = dp(14);
        item.addView(accent, accentLayout);
        TextView label = text(17);
        label.setText(labelRes);
        label.setTextColor(getColorStateList(R.color.category_text));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        item.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        if (badgeRes != 0) {
            TextView badge = text(11);
            badge.setText(badgeRes);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setTextColor(Color.rgb(143, 216, 250));
            badge.setBackgroundResource(R.drawable.bg_tag);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            item.addView(badge);
        }
        item.setOnClickListener(view -> action.run());
        item.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (grid.getVisibility() == View.VISIBLE && !entries.isEmpty()) {
                    grid.requestFocus();
                    grid.setSelection(Math.max(0, grid.getSelectedItemPosition()));
                } else action.run();
                return true;
            }
            return false;
        });
        item.setOnFocusChangeListener((view, hasFocus) -> view.animate()
                .scaleX(hasFocus ? 1.03f : 1f).scaleY(hasFocus ? 1.03f : 1f).setDuration(120).start());
        return item;
    }

    private void markSelectedCategory() {
        boolean special = aiSelected || favoritesSelected || searchSelected;
        sidebarHint.setVisibility(selectedCategory == null && !special ? View.VISIBLE : View.GONE);
        for (int position = 0; position < categories.size(); position++) {
            LinearLayout item = (LinearLayout) categoryViews.getChildAt(position);
            boolean selected = categories.get(position) == selectedCategory;
            item.setSelected(selected);
            item.getChildAt(0).setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        }
        markRow(aiRowView, aiSelected);
        markRow(favoritesRowView, favoritesSelected);
        markRow(searchRowView, searchSelected);
    }

    private void markRow(View row, boolean selected) {
        if (!(row instanceof LinearLayout)) return;
        row.setSelected(selected);
        ((LinearLayout) row).getChildAt(0).setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
    }

    private void focusCategory() {
        if (aiSelected) {
            focusForRemote(aiFirstAction);
            return;
        }
        if (favoritesSelected && favoritesRowView != null) {
            focusForRemote(favoritesRowView);
            return;
        }
        if (searchSelected && searchRowView != null) {
            focusForRemote(searchRowView);
            return;
        }
        int position = Math.max(0, categories.indexOf(selectedCategory));
        if (categoryViews.getChildCount() > position) focusForRemote(categoryViews.getChildAt(position));
        else focusForRemote(refresh);
    }

    private void showAiPanel() {
        if (selectionMode) return;
        aiSelected = true;
        favoritesSelected = false;
        searchSelected = false;
        selectedCategory = null;
        parents.clear();
        markSelectedCategory();
        welcome.setVisibility(View.GONE);
        grid.setVisibility(View.GONE);
        aiPanel.setVisibility(View.VISIBLE);
        heading.setText(R.string.ai_category);
        count.setText("");
        status.setText(R.string.ai_panel_status);
        if (source == null) sourceText.setVisibility(View.GONE);
        refreshAiStatus();
        refreshAiCandidates();
        focusForRemote(aiFirstAction);
    }

    private void refreshAiStatus() {
        if (aiStatus == null) return;
        StringBuilder text = new StringBuilder();
        text.append(AiSettings.hasKey(this) ? getString(R.string.ai_key_set, AiSettings.MODEL)
                : getString(R.string.ai_key_unset));
        text.append('\n').append(aiCandidates.isEmpty() ? getString(R.string.ai_no_images)
                : getString(R.string.ai_candidates, aiCandidates.size()));
        if (aiTitle != null && !aiPicked.isEmpty()) {
            text.append('\n').append(getString(R.string.ai_picked, aiPicked.size(), aiTitle));
        }
        aiStatus.setText(text);
    }

    private void refreshAiCandidates() {
        if (source == null) {
            aiCandidates = new ArrayList<>();
            renderAiPreview();
            return;
        }
        aiStatus.setText(R.string.ai_gathering);
        int request = ++aiEpoch;
        MediaRepository.Source requestedSource = source;
        ImageIndex requestedIndex = index;
        storage.execute(() -> {
            List<MediaEntry> found = new ArrayList<>();
            try {
                gatherImages(requestedSource, requestedSource.root, requestedIndex, found, 0, new int[1]);
            } catch (IOException | RuntimeException failure) {
                // keep the partial result
            }
            main.post(() -> {
                if (isDestroyed() || request != aiEpoch || !aiSelected) return;
                aiCandidates = found;
                renderAiPreview();
                refreshAiStatus();
            });
        });
    }

    private void gatherImages(MediaRepository.Source requested, String location, ImageIndex requestedIndex,
                              List<MediaEntry> out, int depth, int[] visited) throws IOException {
        if (out.size() >= AI_CANDIDATE_LIMIT || visited[0] >= 12 || depth > 2) return;
        visited[0]++;
        for (MediaEntry entry : repository.children(requested, location, requestedIndex)) {
            if (out.size() >= AI_CANDIDATE_LIMIT) return;
            if (entry.kind == MediaEntry.Kind.IMAGE) {
                out.add(entry);
            } else if (entry.kind == MediaEntry.Kind.DIRECTORY) {
                gatherImages(requested, entry.location, requestedIndex, out, depth + 1, visited);
            }
        }
    }

    private void generateFromCandidates(boolean wall) {
        List<MediaEntry> photos = effectivePhotos(wall ? AI_WALL_LIMIT : AI_SHOW_LIMIT);
        if (photos.isEmpty()) {
            refreshAiStatus();
            return;
        }
        openEffect(photos, wall);
    }

    private List<MediaEntry> effectivePhotos(int limit) {
        List<MediaEntry> base = aiPicked.isEmpty() ? aiCandidates : aiPicked;
        return new ArrayList<>(base.subList(0, Math.min(limit, base.size())));
    }

    private List<String> captionsFor(List<MediaEntry> photos) {
        List<String> captions = new ArrayList<>();
        for (MediaEntry entry : photos) {
            String caption = aiCaptions.get(entry.location);
            captions.add(caption == null ? "" : caption);
        }
        return captions;
    }

    private void openEffect(List<MediaEntry> photos, boolean wall) {
        if (!wall) {
            showAiOverlay(photos, null);
            return;
        }
        status.setText(R.string.ai_building);
        Bitmap[] loaded = new Bitmap[photos.size()];
        AtomicInteger done = new AtomicInteger();
        int request = ++pictureEpoch;
        for (int position = 0; position < photos.size(); position++) {
            int slot = position;
            loader.load(photos.get(position).location, 960, 540, false, bitmap -> {
                loaded[slot] = bitmap;
                if (done.incrementAndGet() != photos.size() || isDestroyed() || request != pictureEpoch) return;
                List<Bitmap> bitmaps = new ArrayList<>();
                List<MediaEntry> kept = new ArrayList<>();
                for (int slotIndex = 0; slotIndex < photos.size(); slotIndex++) {
                    if (loaded[slotIndex] != null) {
                        bitmaps.add(loaded[slotIndex]);
                        kept.add(photos.get(slotIndex));
                    }
                }
                if (bitmaps.isEmpty()) {
                    status.setText(R.string.ai_images_failed);
                    return;
                }
                showAiOverlay(kept, bitmaps);
            });
        }
    }

    private void showAiOverlay(List<MediaEntry> photos, List<Bitmap> bitmaps) {
        closeAiShow();
        boolean wall = bitmaps != null;
        String overlayTitle = aiTitle != null && !aiPicked.isEmpty()
                ? aiTitle : getString(wall ? R.string.ai_wall_title : R.string.ai_show_title);
        aiShow = new FrameLayout(this);
        aiShow.setBackgroundColor(Color.BLACK);
        View stage;
        if (wall) {
            PhotoWallView wallView = new PhotoWallView(this);
            wallView.setFocusable(true);
            wallView.setPhotos(overlayTitle, bitmaps, captionsFor(photos));
            stage = wallView;
        } else {
            kenBurns = new KenBurnsStage(this, loader);
            stage = kenBurns;
        }
        aiShow.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        if (!wall) {
            TextView headingBar = text(17);
            headingBar.setTypeface(null, Typeface.BOLD);
            headingBar.setTextColor(Color.WHITE);
            headingBar.setBackgroundResource(R.drawable.bg_scrim_top);
            headingBar.setPadding(dp(28), dp(18), dp(28), dp(46));
            headingBar.setText(getString(R.string.ai_show_heading, overlayTitle));
            aiShow.addView(headingBar);
        }
        LinearLayout bottom = column();
        bottom.setBackgroundResource(R.drawable.bg_scrim_bottom);
        bottom.setPadding(dp(28), dp(52), dp(28), dp(20));
        TextView hint = text(12);
        hint.setText(R.string.ai_show_hint);
        hint.setTextColor(Color.rgb(148, 163, 182));
        bottom.addView(hint);
        aiShow.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        browser.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        root.addView(aiShow, new FrameLayout.LayoutParams(-1, -1));
        if (!wall) kenBurns.start(photos, captionsFor(photos));
        focusForRemote(stage);
    }

    private void closeAiShow() {
        if (aiShow == null) return;
        if (kenBurns != null) kenBurns.stop();
        kenBurns = null;
        root.removeView(aiShow);
        aiShow = null;
        browser.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (selectionMode) return;
        restoreAfterSelection();
    }

    private void startSelection() {
        if (aiCandidates.isEmpty()) {
            refreshAiStatus();
            return;
        }
        browseEntries = entries;
        entries = new ArrayList<>(aiCandidates);
        selectionMode = true;
        selectedLocations.clear();
        aiPanel.setVisibility(View.GONE);
        welcome.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
        heading.setText(R.string.selection_heading);
        status.setText(R.string.selection_hint);
        updateSelectionCount();
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        grid.setSelection(0);
        focusForRemote(grid);
    }

    private void updateSelectionCount() {
        count.setText(getString(R.string.selection_count, selectedLocations.size()));
    }

    private void toggleSelection(int position) {
        if (position < 0 || position >= entries.size()) return;
        MediaEntry entry = entries.get(position);
        if (entry.kind != MediaEntry.Kind.IMAGE) return;
        if (!selectedLocations.remove(entry.location)) selectedLocations.add(entry.location);
        updateSelectionCount();
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
    }

    private void exitSelection() {
        selectionMode = false;
        List<MediaEntry> chosen = new ArrayList<>();
        for (MediaEntry entry : entries) {
            if (selectedLocations.contains(entry.location)) chosen.add(entry);
        }
        entries = browseEntries == null ? new ArrayList<>() : browseEntries;
        browseEntries = null;
        selectedLocations.clear();
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        restoreAfterSelection();
        if (chosen.isEmpty()) return;
        List<MediaEntry> selection = chosen;
        String[] options = {getString(R.string.ai_effect_wall), getString(R.string.ai_effect_show),
                getString(R.string.ai_effect_discard)};
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.ai_effect_chooser, selection.size()))
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        openEffect(new ArrayList<>(selection.subList(0, Math.min(AI_WALL_LIMIT, selection.size()))), true);
                    } else if (which == 1) {
                        openEffect(new ArrayList<>(selection.subList(0, Math.min(AI_SHOW_LIMIT, selection.size()))), false);
                    }
                })
                .show();
    }

    private void restoreAfterSelection() {
        if (aiSelected) {
            grid.setVisibility(View.GONE);
            welcome.setVisibility(View.GONE);
            aiPanel.setVisibility(View.VISIBLE);
            heading.setText(R.string.ai_category);
            count.setText("");
            status.setText(R.string.ai_panel_status);
            refreshAiStatus();
            focusForRemote(aiFirstAction);
        } else {
            restoreCurrentView(null);
        }
    }

    private void restoreCurrentView(String focus) {
        if (favoritesSelected) {
            showFavorites();
        } else if (searchSelected && lastSearchQuery != null) {
            runSearch(lastSearchQuery);
        } else if (aiSelected) {
            restoreAfterSelection();
        } else if (source != null) {
            applyDirectory(currentLocation, currentTitle, entries, focus);
        }
    }

    private void refreshOverrides() {
        titleOverrides.clear();
        tagOverrides.clear();
        if (meta == null) return;
        for (Map.Entry<String, MetadataStore.TitleOverride> entry : meta.allOverrides().entrySet()) {
            MetadataStore.TitleOverride value = entry.getValue();
            if (value.customTitle != null && !value.customTitle.isEmpty()) {
                titleOverrides.put(entry.getKey(), value.customTitle);
            }
            if (value.tags != null && !value.tags.isEmpty()) tagOverrides.put(entry.getKey(), value.tags);
        }
    }

    private static String keyOf(MediaEntry entry) {
        return entry == null ? null : MetadataRules.keyForLocation(entry.location);
    }

    private static boolean isMediaStoreEntry(MediaEntry entry) {
        return entry != null && entry.location != null && entry.location.startsWith("content://media/");
    }

    private String displayName(MediaEntry entry) {
        if (entry == null) return "";
        String key = keyOf(entry);
        String custom = key == null ? null : titleOverrides.get(key);
        return custom == null || custom.isEmpty() ? entry.name : custom;
    }

    private String tagsOf(MediaEntry entry) {
        String key = keyOf(entry);
        String tags = key == null ? null : tagOverrides.get(key);
        return tags == null ? "" : tags;
    }

    private String displayWithTags(MediaEntry entry) {
        String name = displayName(entry);
        String tags = tagsOf(entry);
        return tags.isEmpty() ? name : name + " · " + tags;
    }

    private void showFavorites() {
        if (selectionMode) return;
        aiSelected = false;
        searchSelected = false;
        favoritesSelected = true;
        selectedCategory = null;
        parents.clear();
        markSelectedCategory();
        refreshOverrides();
        int request = ++loadEpoch;
        status.setText(R.string.loading);
        storage.execute(() -> {
            List<MediaEntry> result = new ArrayList<>();
            String missing = getString(R.string.favorite_missing);
            for (MetadataStore.MediaItem item : meta.favoriteItems()) {
                String label = item.present ? item.name : item.name + " " + missing;
                result.add(new MediaEntry(item.location, label, item.kind, item.modifiedMillis, item.durationMillis));
            }
            main.post(() -> {
                if (isDestroyed() || request != loadEpoch || !favoritesSelected) return;
                applySpecialList(result, R.string.favorite_category, R.string.favorites_empty, null);
            });
        });
    }

    private void applySpecialList(List<MediaEntry> loaded, int headingRes, int emptyRes, String summary) {
        aiPanel.setVisibility(View.GONE);
        welcome.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
        heading.setText(headingRes);
        entries = loaded;
        count.setText(getString(R.string.item_count, loaded.size()));
        status.setText(loaded.isEmpty() ? getString(emptyRes)
                : summary != null ? summary : getString(R.string.grid_action_hint));
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        grid.setSelection(0);
        focusForRemote(grid);
    }

    private void promptSearch() {
        if (selectionMode) return;
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint(R.string.search_hint);
        input.setSingleLine(true);
        if (lastSearchQuery != null) {
            input.setText(lastSearchQuery);
            input.setSelection(input.getText().length());
        }
        FrameLayout container = new FrameLayout(this);
        container.setPadding(dp(20), dp(6), dp(20), 0);
        container.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.search_dialog_title)
                .setView(container)
                .setPositiveButton(R.string.search_entry, (d, which) -> runSearch(input.getText().toString()))
                .setNegativeButton(R.string.cancel, null)
                .show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        input.requestFocus();
    }

    private void runSearch(String query) {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty() || selectionMode) return;
        lastSearchQuery = trimmed;
        aiSelected = false;
        favoritesSelected = false;
        searchSelected = true;
        selectedCategory = null;
        parents.clear();
        markSelectedCategory();
        refreshOverrides();
        int request = ++loadEpoch;
        status.setText(R.string.loading);
        storage.execute(() -> {
            List<MediaEntry> result = new ArrayList<>();
            for (MetadataStore.MediaItem item : meta.search(trimmed, 200)) result.add(item.toEntry());
            main.post(() -> {
                if (isDestroyed() || request != loadEpoch || !searchSelected) return;
                applySpecialList(result, R.string.search_heading, R.string.search_empty,
                        getString(R.string.search_results, result.size()));
            });
        });
    }

    private void refreshCurrentList() {
        if (favoritesSelected) {
            showFavorites();
        } else if (searchSelected && lastSearchQuery != null) {
            runSearch(lastSearchQuery);
        } else if (source != null && currentLocation != null) {
            loadDirectory(currentLocation, currentTitle, null, () -> { });
        } else if (grid.getAdapter() != null) {
            ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        }
    }

    private void showItemActions(int position) {
        if (selectionMode || position < 0 || position >= entries.size()) return;
        MediaEntry entry = entries.get(position);
        if (entry.kind == MediaEntry.Kind.DIRECTORY) return;
        String key = keyOf(entry);
        if (key == null) return;
        List<String> options = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        options.add(getString(meta.isFavorite(key) ? R.string.favorite_remove : R.string.favorite_add));
        actions.add(() -> toggleFavorite(entry));
        options.add(getString(R.string.action_edit));
        actions.add(() -> editEntry(entry));
        options.add(getString(R.string.action_delete));
        actions.add(() -> deleteEntry(entry));
        options.add(getString(R.string.action_move));
        actions.add(() -> moveEntry(entry));
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.item_actions, displayWithTags(entry)))
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    if (which >= 0 && which < actions.size()) actions.get(which).run();
                })
                .show();
    }

    private void toggleFavorite(MediaEntry entry) {
        String key = keyOf(entry);
        if (key == null) return;
        boolean now = meta.toggleFavorite(key, entry);
        Toast.makeText(this, now ? R.string.favorite_done : R.string.favorite_removed, Toast.LENGTH_SHORT).show();
        if (favoritesSelected) {
            showFavorites();
        } else if (searchSelected && lastSearchQuery != null) {
            runSearch(lastSearchQuery);
        } else if (grid.getAdapter() != null) {
            ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        }
    }

    private void aiSmartPick() {
        if (!AiSettings.hasKey(this)) {
            configureApiKey();
            return;
        }
        if (aiCandidates.isEmpty()) {
            refreshAiStatus();
            return;
        }
        aiStatus.setText(R.string.ai_analyzing);
        int request = ++aiEpoch;
        List<MediaEntry> sample = new ArrayList<>(
                aiCandidates.subList(0, Math.min(AI_SAMPLE_LIMIT, aiCandidates.size())));
        storage.execute(() -> {
            List<MediaEntry> sent = new ArrayList<>();
            List<String> encoded = new ArrayList<>();
            for (MediaEntry entry : sample) {
                String image = AiClient.encodeJpeg(getContentResolver(), entry.location, 384);
                if (image != null) {
                    sent.add(entry);
                    encoded.add(image);
                }
            }
            String content = null;
            String failure = null;
            if (!encoded.isEmpty()) {
                String requestBody = AiText.buildChatRequest(AiSettings.MODEL,
                        AiText.pickPrompt(sent.size(), sent.size()), encoded);
                for (int attempt = 0; attempt < 4; attempt++) {
                    try {
                        String response = AiClient.post(AiSettings.BASE_URL + "/chat/completions",
                                AiSettings.apiKey(this), requestBody);
                        content = AiClient.chatContent(response);
                        failure = null;
                        break;
                    } catch (IOException | RuntimeException error) {
                        failure = error.getClass().getSimpleName() + ": " + error.getMessage();
                        boolean busy = failure.contains("429") || failure.contains("capacity");
                        if (!busy || attempt == 3) break;
                        try {
                            Thread.sleep(7000);
                        } catch (InterruptedException interrupted) {
                            break;
                        }
                    }
                }
            } else {
                failure = "no encoded images";
            }
            if (content == null) {
                android.util.Log.w("TV-AI", "smartPick failed: " + failure);
            }
            AiText.Plan plan = AiText.parsePlan(content);
            List<MediaEntry> picked = new ArrayList<>();
            Map<String, String> captions = new LinkedHashMap<>();
            String title = null;
            if (plan != null) {
                Set<String> seen = new HashSet<>();
                for (int position = 0; position < plan.picks.size(); position++) {
                    int pick = plan.picks.get(position);
                    if (pick < 0 || pick >= sent.size()) continue;
                    MediaEntry entry = sent.get(pick);
                    if (!seen.add(entry.location)) continue;
                    picked.add(entry);
                    if (position < plan.captions.size()) captions.put(entry.location, plan.captions.get(position));
                }
                if (!picked.isEmpty()) {
                    title = plan.title.isEmpty() ? getString(R.string.ai_wall_title) : plan.title;
                }
            }
            String resolvedTitle = title;
            main.post(() -> {
                if (isDestroyed() || request != aiEpoch || !aiSelected) return;
                if (picked.isEmpty()) {
                    aiStatus.setText(R.string.ai_failed);
                    return;
                }
                aiPicked = picked;
                aiCaptions.clear();
                aiCaptions.putAll(captions);
                aiTitle = resolvedTitle;
                refreshAiStatus();
            });
        });
    }

    private void configureApiKey() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint(R.string.ai_key_hint);
        input.setText(AiSettings.apiKey(this));
        input.setSingleLine(true);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(dp(20), dp(6), dp(20), 0);
        container.addView(input);
        new AlertDialog.Builder(this)
                .setTitle(R.string.ai_key_title)
                .setMessage(R.string.ai_key_message)
                .setView(container)
                .setPositiveButton(R.string.ai_key_save, (dialog, which) -> {
                    AiSettings.saveApiKey(this, input.getText().toString());
                    refreshAiStatus();
                })
                .setNeutralButton(R.string.ai_key_clear, (dialog, which) -> {
                    AiSettings.clearApiKey(this);
                    refreshAiStatus();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void loadDirectory(String location, String title, String focus, Runnable committed) {
        if (source == null) return;
        int request = ++loadEpoch;
        MediaRepository.Source requestedSource = source;
        ImageIndex requestedIndex = index;
        status.setText(R.string.loading);
        storage.execute(() -> {
            try {
                List<MediaEntry> loaded = repository.children(requestedSource, location, requestedIndex);
                main.post(() -> {
                    if (isDestroyed() || request != loadEpoch || source != requestedSource || viewer != null || videoViewer != null) return;
                    committed.run();
                    applyDirectory(location, title, loaded, focus);
                });
            } catch (IOException | RuntimeException failure) {
                main.post(() -> {
                    if (!isDestroyed() && request == loadEpoch) status.setText(R.string.read_failed);
                });
            }
        });
    }

    private void applyDirectory(String location, String title, List<MediaEntry> loaded, String focus) {
        currentLocation = location;
        currentTitle = title;
        entries = loaded;
        aiSelected = false;
        favoritesSelected = false;
        searchSelected = false;
        markSelectedCategory();
        aiPanel.setVisibility(View.GONE);
        if (source != null) {
            sourceText.setText(source.label);
            sourceText.setVisibility(View.VISIBLE);
        }
        welcome.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
        heading.setText(title);
        count.setText(getString(R.string.item_count, loaded.size()));
        status.setText(loaded.isEmpty() ? getString(R.string.empty) + "\n" + modeHint() : modeHint());
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        int position = 0;
        if (focus != null) {
            for (int candidate = 0; candidate < entries.size(); candidate++) {
                if (focus.equals(entries.get(candidate).location)) position = candidate;
            }
        }
        grid.setSelection(position);
        if (focus != null && !entries.isEmpty()) {
            focusForRemote(grid);
            grid.setSelection(position);
        }
    }

    private void focusForRemote(View target) {
        if (target == null) return;
        if (!target.requestFocus()) target.requestFocusFromTouch();
    }

    private String modeHint() {
        if (source.tree != null) {
            boolean persistent = getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(permission -> permission.isReadPermission() && permission.getUri().equals(source.tree));
            return getString(R.string.tree_access) + (persistent ? "" : "\n" + getString(R.string.temporary_grant));
        }
        String hint = getString(checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                ? R.string.library_access : R.string.partial_access);
        return hint + (index == null || index.skippedRows == 0 ? "" : "\n" + getString(R.string.partial_read, index.skippedRows));
    }

    private void openEntry(int position) {
        if (position < 0 || position >= entries.size()) return;
        MediaEntry entry = entries.get(position);
        if (entry.kind == MediaEntry.Kind.DIRECTORY) {
            Frame previous = new Frame(currentLocation, currentTitle, entry.location);
            loadDirectory(entry.location, currentTitle + " / " + entry.name, entry.location, () -> parents.push(previous));
        } else if (entry.kind == MediaEntry.Kind.IMAGE) {
            openImage(entry.location);
        } else openVideo(entry);
    }

    private void openImage(String location) {
        loadEpoch++;
        loadingSource = false;
        status.setText(modeHint());
        images.clear();
        for (MediaEntry entry : entries) if (entry.kind == MediaEntry.Kind.IMAGE) images.add(entry);
        currentImage = 0;
        for (int position = 0; position < images.size(); position++) {
            if (images.get(position).location.equals(location)) currentImage = position;
        }
        if (images.isEmpty()) return;
        viewer = new FrameLayout(this);
        viewer.setBackgroundColor(Color.BLACK);
        picture = new ImageView(this);
        picture.setFocusable(true);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setContentDescription(displayWithTags(images.get(currentImage)));
        viewer.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        pictureHeading = text(17);
        pictureHeading.setTypeface(null, Typeface.BOLD);
        pictureHeading.setTextColor(Color.WHITE);
        pictureHeading.setBackgroundResource(R.drawable.bg_scrim_top);
        pictureHeading.setPadding(dp(28), dp(18), dp(28), dp(46));
        viewer.addView(pictureHeading);
        LinearLayout bottom = column();
        bottom.setBackgroundResource(R.drawable.bg_scrim_bottom);
        bottom.setPadding(dp(28), dp(52), dp(28), dp(20));
        FrameLayout.LayoutParams bottomLayout = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        viewer.addView(bottom, bottomLayout);
        pictureNote = text(14);
        pictureNote.setTextColor(Color.rgb(203, 213, 225));
        pictureNote.setPadding(0, 0, 0, dp(10));
        bottom.addView(pictureNote);
        controls = row();
        addAction(controls, button(R.string.previous, () -> moveImage(-1)));
        addAction(controls, button(R.string.next, () -> moveImage(1)));
        slideshowButton = button(R.string.start_slideshow, () -> {
            if (slideshow) stopSlideshow();
            else {
                slideshow = true;
                slideshowButton.setText(R.string.stop_slideshow);
                controls.setVisibility(View.GONE);
                focusForRemote(picture);
                showImage(currentImage);
            }
        });
        addAction(controls, slideshowButton);
        addAction(controls, button(R.string.retry, () -> { stopSlideshow(); showImage(currentImage); }));
        addAction(controls, button(R.string.back_to_list, this::closeViewer));
        controls.setVisibility(View.GONE);
        bottom.addView(controls);
        picture.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { moveImage(-1); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { moveImage(1); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                stopSlideshow();
                controls.setVisibility(View.VISIBLE);
                focusForRemote(controls.getChildAt(0));
                return true;
            }
            return false;
        });
        browser.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        root.addView(viewer, new FrameLayout.LayoutParams(-1, -1));
        focusForRemote(picture);
        showImage(currentImage);
    }

    private void moveImage(int delta) {
        stopSlideshow();
        int next = BrowserRules.imageIndex(currentImage, delta, images.size(), false);
        if (next != currentImage) showImage(next);
    }

    private void showImage(int position) {
        if (viewer == null || position < 0 || position >= images.size()) return;
        main.removeCallbacks(slideTick);
        currentImage = position;
        MediaEntry entry = images.get(position);
        int request = ++pictureEpoch;
        if (pictureRequest != null) pictureRequest.cancel(true);
        picture.setImageDrawable(null);
        String label = displayWithTags(entry);
        picture.setContentDescription(label);
        pictureHeading.setText(getString(R.string.image_counter, position + 1, images.size(), label));
        pictureNote.setText(R.string.loading);
        pictureRequest = loader.load(entry.location, 1920, 1080, false, bitmap -> {
            if (isDestroyed() || viewer == null || request != pictureEpoch) return;
            if (bitmap == null) {
                stopSlideshow();
                pictureNote.setText(R.string.image_failed);
            } else {
                picture.setImageBitmap(bitmap);
                pictureNote.setText(R.string.image_hint);
                if (slideshow && foreground) main.postDelayed(slideTick, BrowserRules.SLIDESHOW_DELAY_MILLIS);
            }
        });
    }

    private void stopSlideshow() {
        slideshow = false;
        main.removeCallbacks(slideTick);
        if (slideshowButton != null) slideshowButton.setText(R.string.start_slideshow);
    }

    private void closeViewer() {
        if (viewer == null) return;
        stopSlideshow();
        pictureEpoch++;
        if (pictureRequest != null) pictureRequest.cancel(true);
        pictureRequest = null;
        String focus = images.get(currentImage).location;
        picture.setImageDrawable(null);
        root.removeView(viewer);
        viewer = null;
        picture = null;
        pictureHeading = null;
        pictureNote = null;
        controls = null;
        slideshowButton = null;
        browser.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        images.clear();
        restoreCurrentView(focus);
    }

    private void openVideo(MediaEntry target) {
        loadEpoch++;
        loadingSource = false;
        status.setText(modeHint());
        videoQueue.clear();
        for (MediaEntry candidate : entries) {
            if (candidate.kind == MediaEntry.Kind.VIDEO) videoQueue.add(candidate);
        }
        int found = -1;
        for (int position = 0; position < videoQueue.size(); position++) {
            if (videoQueue.get(position).location.equals(target.location)) { found = position; break; }
        }
        if (found < 0) {
            videoQueue.add(0, target);
            found = 0;
        }
        videoQueueIndex = found;
        buildVideoViewer();
        focusForRemote(videoStage);
        prepareQueueItem();
    }

    private void buildVideoViewer() {
        videoPrepared = false;
        videoSeekable = false;
        videoEnded = false;
        videoFailed = false;
        videoViewer = new FrameLayout(this);
        videoViewer.setBackgroundColor(Color.BLACK);
        videoSurface = new VideoView(this);
        videoViewer.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1));
        videoStage = new View(this);
        videoStage.setFocusable(true);
        videoViewer.addView(videoStage, new FrameLayout.LayoutParams(-1, -1));
        videoHeadingView = text(17);
        videoHeadingView.setTypeface(null, Typeface.BOLD);
        videoHeadingView.setTextColor(Color.WHITE);
        videoHeadingView.setBackgroundResource(R.drawable.bg_scrim_top);
        videoHeadingView.setPadding(dp(28), dp(18), dp(28), dp(46));
        videoViewer.addView(videoHeadingView);
        LinearLayout bottom = column();
        bottom.setBackgroundResource(R.drawable.bg_scrim_bottom);
        bottom.setPadding(dp(28), dp(52), dp(28), dp(20));
        videoViewer.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        videoStatus = text(15);
        videoStatus.setTextColor(Color.rgb(232, 238, 246));
        videoStatus.setPadding(0, 0, 0, dp(10));
        bottom.addView(videoStatus);
        videoControls = row();
        videoPlayButton = button(R.string.play, this::toggleVideoPlayback);
        addAction(videoControls, videoPlayButton);
        rewindButton = button(R.string.rewind_10, () -> seekVideo(-BrowserRules.VIDEO_SEEK_STEP_MILLIS));
        addAction(videoControls, rewindButton);
        forwardButton = button(R.string.forward_10, () -> seekVideo(BrowserRules.VIDEO_SEEK_STEP_MILLIS));
        addAction(videoControls, forwardButton);
        videoPrevButton = button(R.string.video_prev, () -> stepQueue(-1));
        addAction(videoControls, videoPrevButton);
        videoNextButton = button(R.string.video_next, () -> stepQueue(1));
        addAction(videoControls, videoNextButton);
        videoLoopButton = button(PlaybackRules.loopLabelRes(videoLoopMode), this::cycleLoop);
        addAction(videoControls, videoLoopButton);
        addAction(videoControls, button(R.string.back_to_list, this::closeVideo));
        rewindButton.setEnabled(false);
        forwardButton.setEnabled(false);
        videoControls.setVisibility(View.GONE);
        bottom.addView(videoControls);
        TextView videoHint = text(12);
        videoHint.setText(R.string.video_hint);
        videoHint.setTextColor(Color.rgb(148, 163, 182));
        videoHint.setPadding(0, dp(8), 0, 0);
        bottom.addView(videoHint);
        videoStage.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { seekVideo(-BrowserRules.VIDEO_SEEK_STEP_MILLIS); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { seekVideo(BrowserRules.VIDEO_SEEK_STEP_MILLIS); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { showVideoControls(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                toggleVideoPlayback();
                return true;
            }
            return false;
        });
        browser.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        root.addView(videoViewer, new FrameLayout.LayoutParams(-1, -1));
    }

    private void prepareQueueItem() {
        if (videoQueue.isEmpty() || videoViewer == null || videoSurface == null) return;
        MediaEntry item = videoQueue.get(videoQueueIndex);
        currentVideoLocation = item.location;
        videoPrepared = false;
        videoSeekable = false;
        videoEnded = false;
        videoFailed = false;
        videoResumeMillis = 0;
        videoLastSaveMs = 0;
        String itemLabel = displayWithTags(item);
        if (videoHeadingView != null) {
            videoHeadingView.setText(videoQueue.size() > 1
                    ? getString(R.string.video_counter, videoQueueIndex + 1, videoQueue.size(), itemLabel)
                    : itemLabel);
        }
        if (videoStage != null) videoStage.setContentDescription(itemLabel);
        MetadataStore.Position saved = meta.position(MetadataRules.keyForLocation(item.location));
        if (saved != null && MetadataRules.isResumable(saved.positionMillis, saved.durationMillis)) {
            videoResumeMillis = saved.positionMillis;
        }
        boolean multi = videoQueue.size() > 1;
        if (videoPrevButton != null) videoPrevButton.setEnabled(multi);
        if (videoNextButton != null) videoNextButton.setEnabled(multi);
        videoSurface.stopPlayback();
        loadVideo();
    }

    private void stepQueue(int delta) {
        if (videoQueue.isEmpty() || videoViewer == null) return;
        int target = PlaybackRules.manualStep(videoQueueIndex, delta, videoQueue.size(), videoLoopMode);
        if (target < 0 || target == videoQueueIndex) return;
        saveVideoProgress();
        videoQueueIndex = target;
        prepareQueueItem();
        scheduleVideoControlsAutoHide();
    }

    private void cycleLoop() {
        videoLoopMode = PlaybackRules.cycleLoopMode(videoLoopMode);
        getPreferences(MODE_PRIVATE).edit().putInt("loop", videoLoopMode).apply();
        if (videoLoopButton != null) videoLoopButton.setText(PlaybackRules.loopLabelRes(videoLoopMode));
    }

    private void loadVideo() {
        if (videoSurface == null) return;
        videoPrepared = false;
        videoSeekable = false;
        videoEnded = false;
        videoFailed = false;
        if (videoPlayButton != null) videoPlayButton.setText(R.string.play);
        if (rewindButton != null) rewindButton.setEnabled(false);
        if (forwardButton != null) forwardButton.setEnabled(false);
        if (videoStatus != null) videoStatus.setText(R.string.video_loading);
        videoSurface.setOnPreparedListener(mp -> {
            if (videoViewer == null) return;
            videoPrepared = true;
            videoEnded = false;
            videoFailed = false;
            long duration = videoSurface.getDuration();
            videoSeekable = duration > 0;
            if (rewindButton != null) rewindButton.setEnabled(videoSeekable);
            if (forwardButton != null) forwardButton.setEnabled(videoSeekable);
            if (videoResumeMillis > 0 && MetadataRules.isResumable(videoResumeMillis, duration)) {
                long upper = duration > 0 ? Math.max(0, duration - 1000) : videoResumeMillis;
                long target = Math.min(videoResumeMillis, upper);
                videoSurface.seekTo((int) Math.min(Integer.MAX_VALUE, target));
                Toast.makeText(this, getString(R.string.video_resumed, BrowserRules.formatTime(target)), Toast.LENGTH_SHORT).show();
            }
            videoResumeMillis = 0;
            if (foreground) videoSurface.start();
            if (videoPlayButton != null) videoPlayButton.setText(videoSurface.isPlaying() ? R.string.pause : R.string.play);
            updateVideoStatus();
            if (foreground) scheduleVideoProgress();
        });
        videoSurface.setOnCompletionListener(mp -> {
            if (videoViewer == null) return;
            if (currentVideoLocation != null) meta.clearPosition(MetadataRules.keyForLocation(currentVideoLocation));
            int next = PlaybackRules.afterCompletion(videoQueueIndex, videoQueue.size(), videoLoopMode);
            if (next >= 0) {
                videoQueueIndex = next;
                main.post(this::prepareQueueItem);
                return;
            }
            videoEnded = true;
            if (videoPlayButton != null) videoPlayButton.setText(R.string.replay);
            updateVideoStatus();
            showVideoControls();
        });
        videoSurface.setOnErrorListener((mp, what, extra) -> {
            if (videoViewer == null) return true;
            main.removeCallbacks(videoProgressTick);
            videoPrepared = false;
            videoSeekable = false;
            videoEnded = false;
            videoFailed = true;
            if (videoPlayButton != null) videoPlayButton.setText(R.string.retry);
            if (rewindButton != null) rewindButton.setEnabled(false);
            if (forwardButton != null) forwardButton.setEnabled(false);
            if (videoStatus != null) videoStatus.setText(R.string.video_failed);
            showVideoControls();
            return true;
        });
        videoSurface.setVideoURI(Uri.parse(currentVideoLocation));
    }

    private void toggleVideoPlayback() {
        if (videoViewer == null) return;
        if (videoFailed) {
            videoSurface.stopPlayback();
            loadVideo();
            return;
        }
        if (!videoPrepared) return;
        if (videoSurface.isPlaying()) {
            videoSurface.pause();
            main.removeCallbacks(videoProgressTick);
            saveVideoProgress();
        } else {
            if (videoEnded) {
                videoEnded = false;
                videoSurface.seekTo(0);
            }
            videoSurface.start();
            scheduleVideoProgress();
        }
        if (videoPlayButton != null) videoPlayButton.setText(videoSurface.isPlaying() ? R.string.pause : R.string.play);
        updateVideoStatus();
        scheduleVideoControlsAutoHide();
    }

    private void seekVideo(long deltaMillis) {
        if (videoViewer == null || !videoPrepared || !videoSeekable || videoFailed) return;
        long duration = videoSurface.getDuration();
        long target = BrowserRules.seekTarget(videoSurface.getCurrentPosition(), deltaMillis, duration);
        videoSurface.seekTo((int) Math.min(Integer.MAX_VALUE, target));
        if (videoEnded && target < duration) {
            videoEnded = false;
            if (videoPlayButton != null) videoPlayButton.setText(videoSurface.isPlaying() ? R.string.pause : R.string.play);
        }
        updateVideoStatus();
        if (foreground) scheduleVideoProgress();
        scheduleVideoControlsAutoHide();
    }

    private void scheduleVideoProgress() {
        main.removeCallbacks(videoProgressTick);
        if (videoViewer != null && videoPrepared && !videoEnded && !videoFailed && foreground) {
            main.postDelayed(videoProgressTick, 500);
        }
    }

    private void saveVideoProgress() {
        if (videoViewer == null || videoSurface == null || !videoPrepared || videoEnded || videoFailed) return;
        if (currentVideoLocation == null) return;
        int position = videoSurface.getCurrentPosition();
        if (position <= 0) return;
        int duration = videoSurface.getDuration();
        meta.savePosition(MetadataRules.keyForLocation(currentVideoLocation), position, duration > 0 ? duration : 0);
        videoLastSaveMs = System.currentTimeMillis();
    }

    private void updateVideoStatus() {
        if (videoStatus == null || videoSurface == null) return;
        if (videoFailed) {
            videoStatus.setText(R.string.video_failed);
            return;
        }
        if (!videoPrepared) {
            videoStatus.setText(R.string.video_loading);
            return;
        }
        long duration = videoSurface.getDuration();
        long position = videoEnded && duration > 0 ? duration : videoSurface.getCurrentPosition();
        String progress = duration > 0
                ? getString(R.string.video_progress, BrowserRules.formatTime(position), BrowserRules.formatTime(duration))
                : BrowserRules.formatTime(position);
        int state = videoEnded ? R.string.video_state_ended
                : videoSurface.isPlaying() ? R.string.video_state_playing : R.string.video_state_paused;
        videoStatus.setText(getString(R.string.video_status, getString(state), progress));
    }

    private void showVideoControls() {
        if (videoControls == null) return;
        videoControls.setVisibility(View.VISIBLE);
        focusForRemote(videoPlayButton);
        scheduleVideoControlsAutoHide();
    }

    private void hideVideoControls() {
        main.removeCallbacks(videoControlsAutoHide);
        if (videoControls != null) videoControls.setVisibility(View.GONE);
        if (videoStage != null) focusForRemote(videoStage);
    }

    private void scheduleVideoControlsAutoHide() {
        main.removeCallbacks(videoControlsAutoHide);
        if (videoControls != null && videoControls.getVisibility() == View.VISIBLE
                && videoSurface != null && videoSurface.isPlaying()
                && videoPrepared && !videoEnded && !videoFailed && foreground) {
            main.postDelayed(videoControlsAutoHide, BrowserRules.VIDEO_CONTROLS_AUTO_HIDE_MILLIS);
        }
    }

    private void closeVideo() {
        if (videoViewer == null) return;
        saveVideoProgress();
        main.removeCallbacks(videoProgressTick);
        main.removeCallbacks(videoControlsAutoHide);
        String focus = currentVideoLocation;
        VideoView surface = videoSurface;
        videoSurface = null;
        if (surface != null) {
            surface.setOnPreparedListener(null);
            surface.setOnCompletionListener(null);
            surface.setOnErrorListener(null);
            surface.stopPlayback();
        }
        root.removeView(videoViewer);
        videoViewer = null;
        videoStage = null;
        videoStatus = null;
        videoControls = null;
        videoPlayButton = null;
        rewindButton = null;
        forwardButton = null;
        videoPrevButton = null;
        videoNextButton = null;
        videoLoopButton = null;
        videoHeadingView = null;
        videoQueue.clear();
        videoQueueIndex = 0;
        videoResumeMillis = 0;
        videoLastSaveMs = 0;
        videoPrepared = false;
        videoSeekable = false;
        videoEnded = false;
        videoFailed = false;
        browser.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        restoreCurrentView(focus);
    }

    @Override public void onBackPressed() {
        if (aiShow != null) {
            closeAiShow();
        } else if (selectionMode) {
            exitSelection();
        } else if (videoViewer != null) {
            if (videoControls.getVisibility() == View.VISIBLE) {
                hideVideoControls();
            } else closeVideo();
        } else if (viewer != null) {
            if (controls.getVisibility() == View.VISIBLE) {
                controls.setVisibility(View.GONE);
                focusForRemote(picture);
            } else closeViewer();
        } else if (!parents.isEmpty()) {
            Frame parent = parents.peek();
            loadDirectory(parent.location, parent.title, parent.focus, parents::pop);
        } else if (grid.hasFocus()) focusCategory();
        else super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        if (loadingSource) return;
        if (source != null && source.tree == null) {
            if (!hasLibraryAccess()) clearSource(R.string.permission_denied);
            else {
                if (videoViewer != null) closeVideo();
                if (viewer != null) closeViewer();
                if (aiShow != null) closeAiShow();
                loadSource(source);
            }
        } else if (source != null && checkUriPermission(Uri.parse(source.root), android.os.Process.myPid(),
                android.os.Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            clearSource(R.string.selection_failed);
        } else if (kenBurns != null && aiShow != null) {
            kenBurns.resume();
        }
    }

    private void clearSource(int message) {
        if (videoViewer != null) closeVideo();
        if (viewer != null) closeViewer();
        loadingSource = false;
        loadEpoch++;
        source = null;
        index = null;
        currentLocation = null;
        currentTitle = null;
        selectedCategory = null;
        aiSelected = false;
        favoritesSelected = false;
        searchSelected = false;
        lastSearchQuery = null;
        aiCandidates.clear();
        aiPicked.clear();
        aiCaptions.clear();
        aiTitle = null;
        aiPanel.setVisibility(View.GONE);
        parents.clear();
        entries.clear();
        categories.clear();
        renderCategories();
        renderAiPreview();
        loader.clear();
        heading.setText(R.string.empty_heading);
        count.setText("");
        sourceText.setText("");
        sourceText.setVisibility(View.GONE);
        grid.setVisibility(View.GONE);
        welcome.setVisibility(View.VISIBLE);
        sidebarHint.setVisibility(View.VISIBLE);
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
        status.setText(message);
        refresh.requestFocus();
    }

    @Override protected void onStop() {
        loadEpoch++;
        loadingSource = false;
        foreground = false;
        stopSlideshow();
        if (kenBurns != null) kenBurns.stop();
        main.removeCallbacks(videoProgressTick);
        main.removeCallbacks(videoControlsAutoHide);
        if (videoSurface != null && videoPrepared && !videoEnded && !videoFailed) {
            videoSurface.pause();
            saveVideoProgress();
            if (videoPlayButton != null) videoPlayButton.setText(R.string.play);
            updateVideoStatus();
        }
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) loader.clear();
    }

    @Override protected void onDestroy() {
        loadEpoch++;
        pictureEpoch++;
        main.removeCallbacksAndMessages(null);
        if (videoSurface != null) {
            VideoView surface = videoSurface;
            videoSurface = null;
            surface.setOnPreparedListener(null);
            surface.setOnCompletionListener(null);
            surface.setOnErrorListener(null);
            surface.stopPlayback();
        }
        videoViewer = null;
        if (libraryObserver != null) {
            getContentResolver().unregisterContentObserver(libraryObserver);
            libraryObserver = null;
        }
        if (scanner != null) scanner.close();
        if (meta != null) meta.close();
        storage.shutdownNow();
        loader.close();
        super.onDestroy();
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        return layout;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(int size) {
        TextView view = new TextView(this);
        view.setTextColor(Color.rgb(231, 236, 244));
        view.setTextSize(size);
        return view;
    }

    private Button button(int label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(getColorStateList(R.color.pill_text));
        button.setBackgroundResource(R.drawable.bg_pill);
        button.setPadding(dp(20), dp(9), dp(20), dp(9));
        button.setMinimumWidth(0);
        button.setMinimumHeight(0);
        button.setGravity(Gravity.CENTER);
        button.setStateListAnimator(null);
        button.setFocusable(true);
        button.setFocusableInTouchMode(true);
        button.setOnClickListener(view -> action.run());
        button.setOnFocusChangeListener((view, hasFocus) -> view.animate()
                .scaleX(hasFocus ? 1.04f : 1f).scaleY(hasFocus ? 1.04f : 1f).setDuration(120).start());
        return button;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private static final class CardHolder {
        final ImageView thumbnail;
        final ImageView playBadge;
        final TextView duration;
        final TextView label;
        final TextView meta;
        final ImageView badge;
        CardHolder(ImageView thumbnail, ImageView playBadge, TextView duration, TextView label, TextView meta,
                   ImageView badge) {
            this.thumbnail = thumbnail;
            this.playBadge = playBadge;
            this.duration = duration;
            this.label = label;
            this.meta = meta;
            this.badge = badge;
        }
    }

    private final class Cards extends BaseAdapter {
        @Override public int getCount() { return entries.size(); }
        @Override public Object getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout card;
            CardHolder holder;
            if (recycled instanceof LinearLayout && recycled.getTag() instanceof CardHolder) {
                card = (LinearLayout) recycled;
                holder = (CardHolder) card.getTag();
            } else {
                card = column();
                card.setPadding(dp(10), dp(10), dp(10), dp(10));
                card.setBackgroundResource(R.drawable.bg_card);
                card.setClipToOutline(true);
                FrameLayout media = new FrameLayout(MainActivity.this);
                media.setBackgroundResource(R.drawable.bg_thumb);
                media.setClipToOutline(true);
                ImageView thumbnail = new ImageView(MainActivity.this);
                thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
                media.addView(thumbnail, new FrameLayout.LayoutParams(-1, -1));
                ImageView playBadge = new ImageView(MainActivity.this);
                playBadge.setImageResource(R.drawable.play_badge);
                playBadge.setVisibility(View.GONE);
                media.addView(playBadge, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
                TextView duration = new TextView(MainActivity.this);
                duration.setTextColor(Color.WHITE);
                duration.setTextSize(11);
                duration.setTypeface(null, Typeface.BOLD);
                duration.setBackgroundResource(R.drawable.duration_chip);
                duration.setPadding(dp(6), dp(2), dp(6), dp(2));
                duration.setVisibility(View.GONE);
                FrameLayout.LayoutParams chip = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
                chip.setMargins(dp(8), dp(8), dp(8), dp(8));
                media.addView(duration, chip);
                ImageView badge = new ImageView(MainActivity.this);
                badge.setImageResource(R.drawable.select_badge);
                badge.setVisibility(View.GONE);
                FrameLayout.LayoutParams badgeLayout = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
                badgeLayout.setMargins(dp(8), dp(8), dp(8), dp(8));
                media.addView(badge, badgeLayout);
                card.addView(media, new LinearLayout.LayoutParams(-1, dp(110)));
                TextView label = text(15);
                label.setTextColor(Color.rgb(232, 238, 246));
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setPadding(dp(2), dp(8), dp(2), 0);
                card.addView(label);
                TextView meta = text(12);
                meta.setTextColor(Color.rgb(126, 140, 160));
                meta.setSingleLine(true);
                meta.setPadding(dp(2), dp(3), dp(2), 0);
                card.addView(meta);
                card.setLayoutParams(new GridView.LayoutParams(-1, dp(182)));
                holder = new CardHolder(thumbnail, playBadge, duration, label, meta, badge);
                card.setTag(holder);
            }
            MediaEntry entry = entries.get(position);
            holder.thumbnail.setTag(entry.location);
            if (entry.kind == MediaEntry.Kind.DIRECTORY) {
                holder.thumbnail.setImageResource(R.drawable.placeholder_folder);
            } else if (entry.kind == MediaEntry.Kind.VIDEO) {
                holder.thumbnail.setImageResource(R.drawable.placeholder_video);
            } else {
                holder.thumbnail.setImageResource(R.drawable.placeholder_image);
            }
            boolean video = entry.kind == MediaEntry.Kind.VIDEO;
            holder.playBadge.setVisibility(video ? View.VISIBLE : View.GONE);
            boolean showDuration = video && entry.durationMillis != null;
            holder.duration.setVisibility(showDuration ? View.VISIBLE : View.GONE);
            if (showDuration) holder.duration.setText(BrowserRules.formatTime(entry.durationMillis));
            String label = displayName(entry);
            holder.label.setText(label);
            holder.badge.setVisibility(selectionMode && selectedLocations.contains(entry.location)
                    ? View.VISIBLE : View.GONE);
            String kindLabel = getString(entry.kind == MediaEntry.Kind.DIRECTORY ? R.string.kind_folder
                    : entry.kind == MediaEntry.Kind.VIDEO ? R.string.kind_video : R.string.kind_image);
            String entryTags = tagsOf(entry);
            holder.meta.setText(entryTags.isEmpty() ? kindLabel : kindLabel + " · " + entryTags);
            card.setContentDescription(entry.kind == MediaEntry.Kind.DIRECTORY ? getString(R.string.folder_label, label)
                    : entry.kind == MediaEntry.Kind.VIDEO ? getString(R.string.video_label, label) : label);
            if (entry.kind == MediaEntry.Kind.IMAGE) loader.load(entry.location, 320, 180, true, bitmap -> {
                if (!isDestroyed() && entry.location.equals(holder.thumbnail.getTag()) && bitmap != null) {
                    holder.thumbnail.setImageBitmap(bitmap);
                }
            });
            return card;
        }
    }
}
