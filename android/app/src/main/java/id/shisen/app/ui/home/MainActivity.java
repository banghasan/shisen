package id.shisen.app.ui.home;

import androidx.appcompat.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.Window;
import android.view.animation.OvershootInterpolator;
import android.transition.AutoTransition;
import android.transition.Transition;
import android.transition.TransitionManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import id.shisen.app.data.subtitle.AiSubtitleService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import id.shisen.app.R;
import id.shisen.app.data.cache.FeedCache;
import id.shisen.app.data.db.MenatapDatabase;
import id.shisen.app.ui.dialog.SettingsDialog;
import id.shisen.app.util.AppSettings;
import id.shisen.app.data.model.Anime;
import id.shisen.app.data.service.AniListClient;
import id.shisen.app.data.service.HiAnimeClient;
import id.shisen.app.data.service.TokuplayClient;
import id.shisen.app.data.service.MiruroClient;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import id.shisen.app.util.AnimeThemeManager;
import id.shisen.app.ui.adapter.AnimeAdapter;
import id.shisen.app.util.AppUpdateManager;
import id.shisen.app.util.HapticHelper;
import id.shisen.app.util.LocaleHelper;
import id.shisen.app.util.SystemUiHelper;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.onAttach(newBase));
    }

    public enum MainTab {
        MUSIM, AIRING, JADWAL, RIWAYAT, FAVORIT, KATALOG, GENRE, PENGATURAN
    }

    public enum TokuTab {
        KATALOG, RIWAYAT, FAVORIT, PENGATURAN
    }

    // Root Layout & Theme Support
    private View layoutMainRoot;

    // Top Aurora Bar & Dynamic Fluid Search Views
    private FrameLayout layoutAuroraTop;
    private LinearLayout layoutTopNormal;
    private ImageView ivHeaderEmblem;
    private TextView tvAppLogo;
    private TextView tvAppLogoKanji;
    public TextView tvCurrentMenuBadge;
    private ProgressBar pbLoading;
    private LinearLayout btnSearchTrigger;
    private int currentHeaderTopInset = 0;

    private LinearLayout layoutTopSearchFluid;
    private ImageButton btnCollapseSearch;
    private EditText etSearch;
    private ImageView btnClearSearch;

    // Main Feed Views
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView rvGrid;
    boolean pendingGridLayoutAnim = false;
    private LinearLayout layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyDesc;

    private id.shisen.app.ui.DeviceNav deviceNav;

    // Menu Items in Folded Floating Menu / TV Left Rail
    public View menuItemMusim, menuItemAiring, menuItemJadwal, menuItemRiwayat, menuItemFavorit, menuItemKatalog, menuItemGenre, menuItemSettings;
    public TextView tvMenuMusim, tvMenuAiring, tvMenuJadwal, tvMenuRiwayat, tvMenuFavorit, tvMenuKatalog, tvMenuGenre, tvMenuSettings;

    // Dedicated Settings View Container & Controller (Lazy ViewStub)
    private ViewStub stubSettingsView;
    private View scrollSettingsView;
    private SettingsViewController settingsViewController;
    private int lastAppliedThemeVersion = -1;
    private int feedLoadSeq = 0;

    public MainTab getCurrentTab() {
        return currentTab;
    }

    private AnimeAdapter gridAdapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final HomeFeedCoordinator feedCoordinator = new HomeFeedCoordinator(this, mainHandler);
    private final HomeSubFilterController subFilterController = new HomeSubFilterController(this);
    private final HomePaginationController paginationController = new HomePaginationController(this, mainHandler);
    private Runnable searchDebounceRunnable;
    private boolean suppressSearchWatch = false;

    private int lastBoundOrientation = -1;

    private MainTab currentTab = MainTab.MUSIM;
    private boolean isTokusatsuMode = false;
    private TokuTab currentTokuTab = TokuTab.KATALOG;
    private String selectedTokuCategory = "Semua";
    private String selectedTokuFormat = "ALL";
    private String selectedTokuStatus = "ALL";
    private final List<String> tokuCategories = new ArrayList<>(TokuplayClient.DEFAULT_CATEGORIES);
    private boolean isSearchExpanded = false;
    boolean focusGridOnNextLoad = false;

    public boolean isTokusatsuMode() {
        return isTokusatsuMode;
    }

    public TokuTab getCurrentTokuTab() {
        return currentTokuTab;
    }

    public boolean isSearchExpanded() {
        return isSearchExpanded;
    }

    public boolean focusFirstGridItem() {
        if (isTokusatsuMode ? (currentTokuTab == TokuTab.PENGATURAN) : (currentTab == MainTab.PENGATURAN)) {
            if (settingsViewController != null) {
                settingsViewController.focusFirstItem();
                return true;
            }
            return false;
        }
        if (rvGrid == null || rvGrid.getVisibility() != View.VISIBLE || rvGrid.getChildCount() <= 0) {
            return false;
        }
        for (int i = 0; i < rvGrid.getChildCount(); i++) {
            View child = rvGrid.getChildAt(i);
            if (child == null) continue;
            View heroBtn = child.findViewById(R.id.btn_hero_play);
            if (heroBtn != null && heroBtn.getVisibility() == View.VISIBLE && heroBtn.isFocusable()) {
                return heroBtn.requestFocus();
            }
            if (child.isFocusable() && child.requestFocus()) {
                return true;
            }
        }
        return false;
    }

    // Contextual Sub-Filter States
    int selectedDayOfWeek = Calendar.MONDAY;
    String selectedGenre = "Action";
    String selectedAiringLane = "ALL";

    // Full Tatap Catalog Cross-Filter States
    private String filterCatalogSort = "popularity";
    private String filterCatalogYear = "";
    private String filterCatalogSeason = "";
    private String filterCatalogMonth = "";
    private String filterCatalogType = "";
    private String filterCatalogStatus = "";

    /* package */ int getFeedLoadSeq() {
        return feedLoadSeq;
    }

    /* package */ List<String> getTokuCategories() {
        return tokuCategories;
    }

    /* package */ String getSelectedTokuCategory() {
        return selectedTokuCategory;
    }

    /* package */ String getSelectedTokuFormat() {
        return selectedTokuFormat;
    }

    /* package */ String getSelectedTokuStatus() {
        return selectedTokuStatus;
    }

    /* package */ String getFilterCatalogSort() {
        return filterCatalogSort;
    }

    /* package */ String getFilterCatalogYear() {
        return filterCatalogYear;
    }

    /* package */ String getFilterCatalogSeason() {
        return filterCatalogSeason;
    }

    /* package */ String getFilterCatalogMonth() {
        return filterCatalogMonth;
    }

    /* package */ String getFilterCatalogType() {
        return filterCatalogType;
    }

    /* package */ String getFilterCatalogStatus() {
        return filterCatalogStatus;
    }

    /* package */ void setFilterCatalogSort(String sort) {
        this.filterCatalogSort = sort;
    }

    /* package */ id.shisen.app.ui.DeviceNav getDeviceNav() {
        return deviceNav;
    }

    /* package */ void resetPaginationPage() {
        paginationController.resetPage();
    }

    /* package */ void applyTokuFilter(String category, String format, String status) {
        selectedTokuCategory = category;
        selectedTokuFormat = format;
        selectedTokuStatus = status;
        currentTokuTab = TokuTab.KATALOG;
        paginationController.resetPage();
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) focusGridOnNextLoad = true;
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
    }

    /* package */ void resetTokuFilterAndReload() {
        resetTokuFilterState();
        currentTokuTab = TokuTab.KATALOG;
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) focusGridOnNextLoad = true;
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
    }

    /* package */ void applyCatalogFilter(String sort, String year, String season, String month, String type, String status) {
        filterCatalogSort = sort;
        filterCatalogYear = year;
        filterCatalogSeason = season;
        filterCatalogMonth = month;
        filterCatalogType = type;
        filterCatalogStatus = status;
        currentTab = MainTab.KATALOG;
        paginationController.resetPage();
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) focusGridOnNextLoad = true;
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
    }

    /* package */ void resetCatalogFilterAndReload() {
        resetCatalogFilterState();
        currentTab = MainTab.KATALOG;
        paginationController.resetPage();
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) focusGridOnNextLoad = true;
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
    }

    /* package */ void applyGenreFilter(String title) {
        setGenreFilter(title);
    }

    /* package */ void resetGenreFilterAndReload() {
        selectedGenre = "Action";
        currentTab = MainTab.GENRE;
        paginationController.resetPage();
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
    }

    /* package */ void notifyGenreDialogDismissed() {
        if (deviceNav != null) {
            deviceNav.onTabChanged(currentTab);
        }
    }

    /* package */ void onLocalCollectionHeaderReady(boolean isHistory, int total, boolean isEmpty) {
        if (isTokusatsuMode
                ? (currentTokuTab != (isHistory ? TokuTab.RIWAYAT : TokuTab.FAVORIT))
                : (currentTab != (isHistory ? MainTab.RIWAYAT : MainTab.FAVORIT))) {
            return;
        }
        subFilterController.showHistoryOrFavoriteBar(isHistory, total, isEmpty);
    }

    /* package */ String[] getDayNames() {
        return new String[]{
                getString(R.string.day_mon),
                getString(R.string.day_tue),
                getString(R.string.day_wed),
                getString(R.string.day_thu),
                getString(R.string.day_fri),
                getString(R.string.day_sat),
                getString(R.string.day_sun)
        };
    }

    static final int[] DAYS_CALENDAR = {
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        lastBoundOrientation = getResources().getConfiguration().orientation;
        setContentView(R.layout.activity_main);
        SystemUiHelper.applySystemBarsTheme(this);

        // Auto-select today in Jakarta / WIB timezone
        Calendar wibCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta"));
        selectedDayOfWeek = wibCal.get(Calendar.DAY_OF_WEEK);

        initViews();
        deviceNav = new id.shisen.app.ui.DeviceNav(this);
        deviceNav.init(getWindow().getDecorView());
        setupWindowInsets();
        setupRecyclerView();
        setupListeners();
        setupBackHandler();
        AniListClient.setSafeModeEnabled(AppSettings.isSafeMode(this));

        // Bersihkan sisa APK pembaruan lama di subfolder updates/ cache
        AppUpdateManager.cleanupAtStart(this);
        // Bersihkan entri cache lama (> 14 hari) di latar belakang
        FeedCache.getInstance(this).cleanupOldCache();

        isTokusatsuMode = AppSettings.isTokusatsuMode(this);
        MainTab targetTab = MainTab.MUSIM;
        TokuTab targetTokuTab = TokuTab.KATALOG;
        if (savedInstanceState != null) {
            isTokusatsuMode = savedInstanceState.getBoolean("saved_toku_mode", isTokusatsuMode);
            String tabName = savedInstanceState.getString("saved_tab");
            if (tabName != null) {
                try {
                    targetTab = MainTab.valueOf(tabName);
                } catch (Exception ignored) {}
            }
            String tokuTabName = savedInstanceState.getString("saved_toku_tab");
            if (tokuTabName != null) {
                try {
                    targetTokuTab = TokuTab.valueOf(tokuTabName);
                } catch (Exception ignored) {}
            }
            String savedCat = savedInstanceState.getString("saved_toku_cat");
            if (savedCat != null && !savedCat.isEmpty()) {
                selectedTokuCategory = savedCat;
            }
            String savedFmt = savedInstanceState.getString("saved_toku_format");
            if (savedFmt != null && !savedFmt.isEmpty()) {
                selectedTokuFormat = savedFmt;
            }
            String savedStatus = savedInstanceState.getString("saved_toku_status");
            if (savedStatus != null && !savedStatus.isEmpty()) {
                selectedTokuStatus = savedStatus;
            }
            paginationController.setCurrentPage(savedInstanceState.getInt("saved_page", 1));
        }
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) {
            focusGridOnNextLoad = true;
        }
        updateModeUI();
        if (isTokusatsuMode) {
            refreshTokuCategoriesAsync();
            selectTokuTab(targetTokuTab);
        } else {
            selectTab(targetTab);
        }

        // Logger performa DEBUG-ONLY: reportFullyDrawn resmi + log cold start sekali
        getWindow().getDecorView().post(() -> {
            id.shisen.app.util.PerfLogger.onFullyDrawn();
            try { reportFullyDrawn(); } catch (Throwable ignored) {}
        });

        // Silent background update check on app launch
        mainHandler.postDelayed(() -> AppUpdateManager.getInstance().checkUpdate(this, false), 2500);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("saved_toku_mode", isTokusatsuMode);
        if (currentTab != null) {
            outState.putString("saved_tab", currentTab.name());
        }
        if (currentTokuTab != null) {
            outState.putString("saved_toku_tab", currentTokuTab.name());
        }
        outState.putString("saved_toku_cat", selectedTokuCategory);
        outState.putString("saved_toku_format", selectedTokuFormat);
        outState.putString("saved_toku_status", selectedTokuStatus);
        outState.putInt("saved_page", paginationController.getCurrentPage());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (lastAppliedThemeVersion != AnimeThemeManager.getThemeVersion()) {
            applyCurrentTheme();
        }
        if (isTokusatsuMode
                ? (currentTokuTab == TokuTab.RIWAYAT || currentTokuTab == TokuTab.FAVORIT)
                : (currentTab == MainTab.RIWAYAT || currentTab == MainTab.FAVORIT)) {
            loadCurrentFeed();
        }
        if (id.shisen.app.ui.player.PlayerKeys.isTv() && getCurrentFocus() == null && rvGrid != null) {
            rvGrid.post(() -> {
                if (getCurrentFocus() == null && !focusFirstGridItem() && menuItemMusim != null) {
                    menuItemMusim.requestFocus();
                }
            });
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /* package */ void applyCurrentTheme() {
        lastAppliedThemeVersion = AnimeThemeManager.getThemeVersion();
        int accent = AnimeThemeManager.getPrimaryAccentColor(this);
        int surface = AnimeThemeManager.getSurfaceColor(this);
        boolean isTv = id.shisen.app.ui.player.PlayerKeys.isTv();
        boolean isTensura = !isTv && AnimeThemeManager.isTensuraTheme(this);
        boolean isLiquidGlassTheme = AnimeThemeManager.isLiquidGlassTheme(this);
        boolean isLiquidGlass = !isTv && isLiquidGlassTheme;
        boolean isClassic = !isTv && AnimeThemeManager.isClassicTheme(this);
        boolean isAero = !isTv && AnimeThemeManager.isAeroTheme(this);
        boolean isModernSkin = !isTv && (AnimeThemeManager.isCatppuccinTheme(this)
                || AnimeThemeManager.isYorhaTheme(this) || AnimeThemeManager.isMangaInkTheme(this)
                || AnimeThemeManager.isSakuraTheme(this));

        if (layoutMainRoot != null) {
            layoutMainRoot.setBackground(AnimeThemeManager.createRootCanvasDrawable(this));
        }
        SystemUiHelper.applySystemBarsTheme(this);

        if (ivHeaderEmblem != null && !isTv) {
            float d = getResources().getDisplayMetrics().density;
            android.view.ViewGroup.LayoutParams lp = ivHeaderEmblem.getLayoutParams();
            if (lp != null) {
                int sz = Math.round(24f * d);
                if (lp.width != sz || lp.height != sz) {
                    lp.width = sz;
                    lp.height = sz;
                    ivHeaderEmblem.setLayoutParams(lp);
                }
            }
            ivHeaderEmblem.setImageResource(R.drawable.ic_shisen_emblem);
            ivHeaderEmblem.setImageTintList(android.content.res.ColorStateList.valueOf(accent));
            ivHeaderEmblem.setPadding(0, 0, 0, 0);
            ivHeaderEmblem.setBackground(null);
        }
        ImageView ivAppLogoIcon = findViewById(R.id.iv_app_logo_icon);
        if (ivAppLogoIcon != null) {
            ivAppLogoIcon.setImageResource(R.drawable.ic_shisen_emblem);
            ivAppLogoIcon.setImageTintList(android.content.res.ColorStateList.valueOf(accent));
            ivAppLogoIcon.setPadding(0, 0, 0, 0);
            ivAppLogoIcon.setBackground(null);
        }
        int headerIconTint = (isTensura || isLiquidGlassTheme || isAero) ? 0xFFE8F4FF : accent;
        for (int btnId : new int[]{R.id.btn_downloads_trigger, R.id.btn_surprise_trigger}) {
            View headerBtn = findViewById(btnId);
            if (headerBtn instanceof ImageView) {
                ((ImageView) headerBtn).setImageTintList(android.content.res.ColorStateList.valueOf(headerIconTint));
                if (!isTv) {
                    AnimeThemeManager.applyBackgroundPreservingPadding(
                            headerBtn, AnimeThemeManager.createFrostedIconButtonDrawable(this));
                } else {
                    AnimeThemeManager.applyBackgroundPreservingPadding(
                            headerBtn, AnimeThemeManager.createTvFocusDrawable(this, false));
                }
            }
        }
        if (tvAppLogo != null) {
            tvAppLogo.setTextColor(0xFFF3F4F6);
        }
        if (tvAppLogoKanji != null) {
            tvAppLogoKanji.setTextColor(accent);
        }
        if (tvCurrentMenuBadge != null) {
            AnimeThemeManager.applyBackgroundPreservingPadding(
                    tvCurrentMenuBadge,
                    !isTv ? AnimeThemeManager.createSaoHeaderBadgeDrawable(this)
                          : AnimeThemeManager.createSearchCapsuleDrawable(this));
            if (!isTv) {
                tvCurrentMenuBadge.setTextColor((isTensura || isLiquidGlass || isAero) ? 0xFFE8F4FF : accent);
            }
        }
        if (pbLoading != null) {
            pbLoading.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(accent));
        }
        if (btnSearchTrigger != null) {
            int searchIconTint = isLiquidGlassTheme ? headerIconTint : accent;
            for (int i = 0; i < btnSearchTrigger.getChildCount(); i++) {
                View child = btnSearchTrigger.getChildAt(i);
                if (child instanceof ImageView) {
                    ((ImageView) child).setImageTintList(android.content.res.ColorStateList.valueOf(searchIconTint));
                }
            }
            if (!isTv) {
                AnimeThemeManager.applyBackgroundPreservingPadding(
                        btnSearchTrigger, AnimeThemeManager.createSaoHeaderSearchDrawable(this, false));
            } else {
                AnimeThemeManager.applyBackgroundPreservingPadding(
                        btnSearchTrigger, AnimeThemeManager.createTvFocusDrawable(this, false));
            }
        }
        if (btnCollapseSearch != null) {
            btnCollapseSearch.setImageTintList(android.content.res.ColorStateList.valueOf(isLiquidGlassTheme ? headerIconTint : accent));
            if (isTv) {
                AnimeThemeManager.applyBackgroundPreservingPadding(
                        btnCollapseSearch, AnimeThemeManager.createTvFocusDrawable(this, false));
            }
        }
        if (layoutTopSearchFluid != null) {
            layoutTopSearchFluid.setBackground(null);
            if (isTv) {
                View searchInputBox = findViewById(R.id.layout_search_input_box);
                AnimeThemeManager.applyBackgroundPreservingPadding(
                        searchInputBox != null ? searchInputBox : layoutTopSearchFluid,
                        AnimeThemeManager.createSearchCapsuleDrawable(this));
            } else if (layoutTopSearchFluid instanceof ViewGroup && ((ViewGroup) layoutTopSearchFluid).getChildCount() > 1) {
                View searchInputBox = ((ViewGroup) layoutTopSearchFluid).getChildAt(1);
                if (searchInputBox != null) {
                    AnimeThemeManager.applyBackgroundPreservingPadding(
                            searchInputBox, AnimeThemeManager.createSaoHeaderSearchDrawable(this, true));
                }
            }
        }
        if (!isTv && layoutAuroraTop != null) {
            AnimeThemeManager.applyBackgroundPreservingPadding(
                    layoutAuroraTop, AnimeThemeManager.createAuroraHeaderDrawable(this, currentHeaderTopInset));
        }
        View topbarDivider = findViewById(R.id.view_topbar_divider);
        if (topbarDivider != null) {
            int dividerCenter = isLiquidGlassTheme
                    ? 0x59FFFFFF
                    : AnimeThemeManager.withAlpha(accent, isTv ? 0x4D : 0x66);
            topbarDivider.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0x00000000, dividerCenter, 0x00000000}));
        }
        subFilterController.applyTheme(isTv, accent, isLiquidGlass, isAero, isClassic);
        paginationController.applyTheme(isTv, accent, isTensura, isLiquidGlass, isAero);
        if (swipeRefresh != null) {
            swipeRefresh.setColorSchemeColors(accent);
            swipeRefresh.setProgressBackgroundColorSchemeColor(
                    isLiquidGlassTheme ? AnimeThemeManager.withAlpha(surface, 0xFF) : surface);
        }
        if (deviceNav != null) {
            deviceNav.applyTheme();
            deviceNav.onTabChanged(currentTab);
        }
        HorizontalScrollView scrollSubFilters = subFilterController.getScrollSubFilters();
        if (scrollSubFilters != null && scrollSubFilters.getVisibility() == View.VISIBLE) {
            updateSubFilterUI();
        }
        if (rvGrid != null) {
            rvGrid.getRecycledViewPool().clear();
        }
        if (gridAdapter != null && gridAdapter.getItemCount() > 0) {
            gridAdapter.notifyDataSetChanged();
        }
        if (settingsViewController != null) {
            settingsViewController.applyTheme();
        }
        applyLayoutModeChrome();
    }

    /** Menyesuaikan tipografi header, jarak, & tombol split sesuai 4 mode tata letak Mobile. */
    private void applyLayoutModeChrome() {
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) return;
        String mode = AppSettings.getUiLayoutMode(this);
        boolean isEditorial = AppSettings.LAYOUT_EDITORIAL.equals(mode);
        boolean isCompact = AppSettings.LAYOUT_COMPACT.equals(mode);
        boolean isShelf = AppSettings.LAYOUT_SHELF.equals(mode);
        boolean hasSidebar = findViewById(R.id.layout_tv_side_rail) != null;
        float d = getResources().getDisplayMetrics().density;

        if (tvAppLogo != null && !hasSidebar) {
            tvAppLogo.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    isEditorial ? 17f : (isCompact ? 14.5f : 16f));
            tvAppLogo.setLetterSpacing(isEditorial ? 0.16f : (isCompact ? 0.06f : (isShelf ? 0.09f : 0.10f)));
        }
        if (tvAppLogoKanji != null && !hasSidebar) {
            boolean hasKanji = !TextUtils.isEmpty(getString(R.string.app_logo_kanji));
            int screenWidthDp = Math.round(getResources().getDisplayMetrics().widthPixels / d);
            tvAppLogoKanji.setVisibility((!isCompact && hasKanji && screenWidthDp >= 350) ? View.VISIBLE : View.GONE);
        }
        if (!hasSidebar) {
            int screenWidthDp = Math.round(getResources().getDisplayMetrics().widthPixels / d);
            updatePortraitHeaderCompactness(screenWidthDp, d);
        }
        if (tvCurrentMenuBadge != null) {
            tvCurrentMenuBadge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    isEditorial ? 9.5f : (isCompact ? 8.5f : 9f));
            tvCurrentMenuBadge.setLetterSpacing(isEditorial ? 0.09f : (isCompact ? 0.04f : 0.06f));
        }
        subFilterController.applyLayoutPadding(
                Math.round(12f * d),
                Math.round((isCompact ? 2f : (isEditorial || isShelf ? 6f : 5f)) * d));
        paginationController.applySplitSize(Math.round(44f * d));
    }

    /** Mencegah overflow header portrait pada layar sempit (320-399dp) dengan tombol cari ikon ringkas. */
    private void updatePortraitHeaderCompactness(int availWidthDp, float density) {
        if (btnSearchTrigger == null || id.shisen.app.ui.player.PlayerKeys.isTv()) return;
        boolean showSearchLabel = availWidthDp >= 400;
        for (int i = 0; i < btnSearchTrigger.getChildCount(); i++) {
            View child = btnSearchTrigger.getChildAt(i);
            if (child instanceof TextView) {
                child.setVisibility(showSearchLabel ? View.VISIBLE : View.GONE);
            }
        }
        int padH = Math.round((showSearchLabel ? 8f : 0f) * density);
        int padV = Math.round(6f * density);
        if (btnSearchTrigger.getPaddingLeft() != padH || btnSearchTrigger.getPaddingTop() != padV) {
            btnSearchTrigger.setPadding(padH, padV, padH, padV);
        }
    }

    /* package */ void applyUiLayoutMode() {
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) return;
        syncAdapterLayoutMode(true);
        if (!isTokusatsuMode && (currentTab == MainTab.AIRING || currentTab == MainTab.KATALOG)
                && gridAdapter != null && gridAdapter.getItemCount() > 0) {
            List<Anime> snapshot = gridAdapter.getItemsSnapshot();
            if (shouldShowHero() && !snapshot.isEmpty()) {
                Anime hero = snapshot.get(0);
                List<Anime> rest = snapshot.size() > 1 ? snapshot.subList(1, snapshot.size()) : new ArrayList<>();
                gridAdapter.updateFeed(hero, rest);
            } else {
                gridAdapter.updateFeed(null, snapshot);
            }
        }
        applyLayoutModeChrome();
        if (deviceNav != null) {
            deviceNav.updateNavigationChrome();
        }
        boolean isSettings = isTokusatsuMode ? (currentTokuTab == TokuTab.PENGATURAN) : (currentTab == MainTab.PENGATURAN);
        boolean isJadwal = !isTokusatsuMode && currentTab == MainTab.JADWAL;
        if (paginationController.isLastPaginationVisible() && !isSettings && !isJadwal) {
            paginationController.restoreIfVisible();
        } else {
            hideAllPaginationChrome();
        }
        if (layoutMainRoot != null) {
            layoutMainRoot.requestApplyInsets();
        }
    }

    private boolean shouldAllowSwimlanesForCurrentFeed() {
        // Mode LAYOUT_SHELF kini memakai Etalase Sorotan (Hero + grid 2 kolom), bukan swimlane horizontal.
        return false;
    }

    private void syncAdapterLayoutMode(boolean clearPool) {
        if (id.shisen.app.ui.player.PlayerKeys.isTv() || gridAdapter == null) return;
        if (clearPool && rvGrid != null) {
            rvGrid.getRecycledViewPool().clear();
        }
        if (rvGrid != null && rvGrid.getLayoutManager() instanceof GridLayoutManager) {
            GridLayoutManager glm = (GridLayoutManager) rvGrid.getLayoutManager();
            int nextSpan = calculateGridSpan();
            if (glm.getSpanCount() != nextSpan) {
                glm.setSpanCount(nextSpan);
            }
        }
        gridAdapter.setLayoutMode(AppSettings.getUiLayoutMode(this), shouldAllowSwimlanesForCurrentFeed());
    }

    private void initViews() {
        layoutMainRoot = findViewById(R.id.layout_main_root);
        layoutAuroraTop = findViewById(R.id.layout_aurora_top);
        layoutTopNormal = findViewById(R.id.layout_top_normal);
        ivHeaderEmblem = findViewById(R.id.iv_header_emblem);
        tvAppLogo = findViewById(R.id.tv_app_logo);
        tvAppLogoKanji = findViewById(R.id.tv_app_logo_kanji);
        String kanji = getString(R.string.app_logo_kanji);
        if (tvAppLogoKanji != null) {
            if (TextUtils.isEmpty(kanji)) {
                tvAppLogoKanji.setVisibility(View.GONE);
            } else {
                tvAppLogoKanji.setText(kanji);
                tvAppLogoKanji.setVisibility(View.VISIBLE);
            }
        }
        tvCurrentMenuBadge = findViewById(R.id.tv_current_menu_badge);
        pbLoading = findViewById(R.id.pb_header_loading);
        btnSearchTrigger = findViewById(R.id.btn_search_trigger);
        id.shisen.app.util.MotionHelper.attachLiquidGlassTouch(btnSearchTrigger);
        View btnSurpriseTrigger = findViewById(R.id.btn_surprise_trigger);
        if (btnSurpriseTrigger != null) {
            id.shisen.app.util.MotionHelper.attachLiquidGlassTouch(btnSurpriseTrigger);
            btnSurpriseTrigger.setOnClickListener(v -> {
                HapticHelper.performClick(v);
                List<Anime> pool = gridAdapter != null ? gridAdapter.getItemsSnapshot() : null;
                new SurpriseCardDialog(this, pool).show();
            });
        }
        View btnDownloadsTrigger = findViewById(R.id.btn_downloads_trigger);
        if (btnDownloadsTrigger != null) {
            id.shisen.app.util.MotionHelper.attachLiquidGlassTouch(btnDownloadsTrigger);
            btnDownloadsTrigger.setOnClickListener(v -> {
                HapticHelper.performClick(v);
                id.shisen.app.ui.dialog.DownloadsDialog.show(this);
            });
        }

        layoutTopSearchFluid = findViewById(R.id.layout_top_search_fluid);
        btnCollapseSearch = findViewById(R.id.btn_collapse_search);
        etSearch = findViewById(R.id.et_search);
        btnClearSearch = findViewById(R.id.btn_clear_search);

        subFilterController.bindViews();

        swipeRefresh = findViewById(R.id.swipe_refresh);
        rvGrid = findViewById(R.id.rv_anime_grid);
        layoutEmpty = findViewById(R.id.layout_empty);
        tvEmptyTitle = findViewById(R.id.tv_empty_title);
        tvEmptyDesc = findViewById(R.id.tv_empty_desc);

        menuItemMusim = findViewById(R.id.menu_item_musim);
        menuItemAiring = findViewById(R.id.menu_item_airing);
        menuItemJadwal = findViewById(R.id.menu_item_jadwal);
        menuItemRiwayat = findViewById(R.id.menu_item_riwayat);
        menuItemFavorit = findViewById(R.id.menu_item_favorit);
        menuItemKatalog = findViewById(R.id.menu_item_katalog);
        menuItemGenre = findViewById(R.id.menu_item_genre);
        menuItemSettings = findViewById(R.id.menu_item_settings);

        tvMenuMusim = findViewById(R.id.tv_menu_musim);
        tvMenuAiring = findViewById(R.id.tv_menu_airing);
        tvMenuJadwal = findViewById(R.id.tv_menu_jadwal);
        tvMenuRiwayat = findViewById(R.id.tv_menu_riwayat);
        tvMenuFavorit = findViewById(R.id.tv_menu_favorit);
        tvMenuKatalog = findViewById(R.id.tv_menu_katalog);
        tvMenuGenre = findViewById(R.id.tv_menu_genre);
        tvMenuSettings = findViewById(R.id.tv_menu_settings);

        stubSettingsView = findViewById(R.id.stub_settings_view);
        scrollSettingsView = findViewById(R.id.scroll_settings_view);
        if (scrollSettingsView != null && settingsViewController == null) {
            settingsViewController = new SettingsViewController(this, scrollSettingsView);
        }

        paginationController.bindViews();

        applyCurrentTheme();
    }

    private void setupWindowInsets() {
        if (layoutMainRoot == null) return;
        ViewCompat.setOnApplyWindowInsetsListener(layoutMainRoot, (v, windowInsets) -> {
            androidx.core.graphics.Insets statusBars = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars());
            androidx.core.graphics.Insets displayCutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets navBars = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars());

            int topInset = Math.max(statusBars.top, displayCutout.top);
            int bottomInset = navBars.bottom;
            int leftInset = Math.max(navBars.left, displayCutout.left);
            int rightInset = Math.max(navBars.right, displayCutout.right);
            float density = getResources().getDisplayMetrics().density;

            boolean hasSidebar = !id.shisen.app.ui.player.PlayerKeys.isTv()
                    && findViewById(R.id.layout_tv_side_rail) != null;
            String layoutMode = id.shisen.app.ui.player.PlayerKeys.isTv()
                    ? AppSettings.LAYOUT_ORIGINAL : AppSettings.getUiLayoutMode(this);
            boolean isEditorial = AppSettings.LAYOUT_EDITORIAL.equals(layoutMode);
            boolean isCompact = AppSettings.LAYOUT_COMPACT.equals(layoutMode);
            boolean isShelf = AppSettings.LAYOUT_SHELF.equals(layoutMode);

            if (layoutAuroraTop != null) {
                currentHeaderTopInset = topInset;
                int baseDp = hasSidebar
                        ? (isEditorial ? 46 : 42)
                        : (isCompact ? 46 : (isEditorial ? 50 : 48));
                int baseHeight = Math.round(baseDp * density);
                ViewGroup.LayoutParams lp = layoutAuroraTop.getLayoutParams();
                if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    layoutAuroraTop.setLayoutParams(lp);
                }
                layoutAuroraTop.setMinimumHeight(baseHeight + topInset);
                layoutAuroraTop.setPadding(hasSidebar ? 0 : leftInset, topInset, rightInset, 0);
                if (!id.shisen.app.ui.player.PlayerKeys.isTv()) {
                    AnimeThemeManager.applyBackgroundPreservingPadding(
                            layoutAuroraTop, AnimeThemeManager.createAuroraHeaderDrawable(this, currentHeaderTopInset));
                }
            }
            if (!hasSidebar && !id.shisen.app.ui.player.PlayerKeys.isTv()) {
                int availWidthDp = Math.round((getResources().getDisplayMetrics().widthPixels - leftInset - rightInset) / density);
                updatePortraitHeaderCompactness(availWidthDp, density);
                if (tvAppLogoKanji != null) {
                    boolean hasKanji = !TextUtils.isEmpty(getString(R.string.app_logo_kanji));
                    tvAppLogoKanji.setVisibility((!isCompact && hasKanji && availWidthDp >= 350) ? View.VISIBLE : View.GONE);
                }
            }

            if (deviceNav != null) {
                deviceNav.applyInsets(topInset, bottomInset, leftInset, rightInset, density);
            }

            boolean usesDedicatedBottomNav = !hasSidebar && AppSettings.usesBottomDockNavigation(this);
            if (rvGrid != null) {
                int bottomDp = hasSidebar ? 18 : (usesDedicatedBottomNav ? (isCompact ? 96 : (isEditorial ? 88 : 90)) : 80);
                int basePaddingBottom = (int) (bottomDp * density);
                int finalBottom = basePaddingBottom + (hasSidebar ? 0 : bottomInset);
                int basePaddingH = (int) ((isCompact ? 4 : (isEditorial ? 12 : (isShelf ? 6 : 8))) * density);
                int basePaddingTop = (int) ((isCompact ? 4 : (isEditorial ? 10 : (isShelf ? 8 : 6))) * density);
                rvGrid.setPadding((hasSidebar ? 0 : leftInset) + basePaddingH, basePaddingTop, rightInset + basePaddingH, finalBottom);
            }
            if (!id.shisen.app.ui.player.PlayerKeys.isTv()) {
                int splitBottomDp = usesDedicatedBottomNav ? (isCompact ? 76 : (isShelf ? 73 : 71)) : 14;
                int splitBottom = Math.round(splitBottomDp * density) + (hasSidebar ? 0 : bottomInset);
                paginationController.applySplitBottomMargin(splitBottom);
            }
            if (scrollSettingsView != null && !id.shisen.app.ui.player.PlayerKeys.isTv()) {
                int settingsBottom = usesDedicatedBottomNav
                        ? ((int) ((isCompact ? 92 : 84) * density) + bottomInset)
                        : ((int) ((hasSidebar ? 24 : 84) * density) + bottomInset);
                scrollSettingsView.setPadding(
                        scrollSettingsView.getPaddingLeft(),
                        scrollSettingsView.getPaddingTop(),
                        hasSidebar ? rightInset : 0,
                        settingsBottom);
            }

            return windowInsets;
        });
    }

    private void setupRecyclerView() {
        if (gridAdapter == null) {
            gridAdapter = new AnimeAdapter(this);
        }
        gridAdapter.setOnSwimlaneMoreClickListener(tag -> {
            if ("schedule".equals(tag)) {
                selectMenuItem(MainTab.JADWAL);
            } else if ("airing".equals(tag)) {
                selectMenuItem(MainTab.AIRING);
            } else {
                selectMenuItem(MainTab.KATALOG);
            }
        });
        gridAdapter.setLayoutMode(AppSettings.getUiLayoutMode(this), shouldAllowSwimlanesForCurrentFeed());
        int gridSpan = calculateGridSpan();
        GridLayoutManager glm = new GridLayoutManager(this, gridSpan);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                int type = gridAdapter.getItemViewType(position);
                if (type == AnimeAdapter.VIEW_TYPE_HERO
                        || type == AnimeAdapter.VIEW_TYPE_HEADER
                        || type == AnimeAdapter.VIEW_TYPE_SWIMLANE) {
                    return glm.getSpanCount(); // Spans full columns for Hero, Headers, & Swimlanes
                }
                return 1;
            }
        });
        rvGrid.setLayoutManager(glm);
        rvGrid.setItemViewCacheSize(12);
        rvGrid.setAdapter(gridAdapter);
        applyMotionPreference();

        paginationController.attachScrollListener(rvGrid);
    }

    private int calculateGridSpan() {
        float density = getResources().getDisplayMetrics().density;
        int widthDp = (int) (getResources().getDisplayMetrics().widthPixels / density);
        if (deviceNav != null) {
            return deviceNav.getGridSpan(widthDp);
        }
        if (widthDp >= 920) return 5;
        if (widthDp >= 640) return 4;
        if (widthDp >= 480) return 3;
        return 2;
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!id.shisen.app.ui.player.PlayerKeys.isTv() && newConfig.orientation != lastBoundOrientation) {
            rebindOrientationLayout(newConfig.orientation);
            return;
        }
        if (rvGrid != null && rvGrid.getLayoutManager() instanceof GridLayoutManager) {
            ((GridLayoutManager) rvGrid.getLayoutManager()).setSpanCount(calculateGridSpan());
            if (gridAdapter != null) {
                gridAdapter.notifyDataSetChanged();
            }
        }
        if (layoutMainRoot != null) {
            layoutMainRoot.requestApplyInsets();
        }
    }

    private void rebindOrientationLayout(int newOrientation) {
        String savedSearch = etSearch != null ? etSearch.getText().toString() : "";
        boolean wasSearchExpanded = isSearchExpanded;
        boolean wasEmpty = layoutEmpty != null && layoutEmpty.getVisibility() == View.VISIBLE;

        lastBoundOrientation = newOrientation;
        // Putus referensi DeviceNav & lazy SettingsView sebelum setContentView() orientasi baru
        deviceNav = null;
        settingsViewController = null;
        scrollSettingsView = null;
        stubSettingsView = null;
        lastAppliedThemeVersion = -1;
        setContentView(R.layout.activity_main);
        SystemUiHelper.applySystemBarsTheme(this);

        initViews();
        deviceNav = new id.shisen.app.ui.DeviceNav(this);
        deviceNav.init(getWindow().getDecorView());
        setupWindowInsets();
        setupRecyclerView();

        // Pulihkan query sebelum setupListeners() agar TextWatcher tidak memicu fetch ulang
        if (etSearch != null && !savedSearch.isEmpty()) {
            etSearch.setText(savedSearch);
            etSearch.setSelection(savedSearch.length());
        }
        if (btnClearSearch != null) {
            btnClearSearch.setVisibility(savedSearch.trim().isEmpty() ? View.GONE : View.VISIBLE);
        }

        setupListeners();

        if (wasSearchExpanded) {
            isSearchExpanded = true;
            if (layoutTopNormal != null) layoutTopNormal.setVisibility(View.GONE);
            if (layoutTopSearchFluid != null) {
                layoutTopSearchFluid.setVisibility(View.VISIBLE);
                layoutTopSearchFluid.setAlpha(1.0f);
            }
        }

        updateModeUI();
        updateTabsUI();
        updateSubFilterUI();

        boolean isSettings = isTokusatsuMode ? (currentTokuTab == TokuTab.PENGATURAN) : (currentTab == MainTab.PENGATURAN);
        if (isSettings) {
            if (swipeRefresh != null) swipeRefresh.setVisibility(View.GONE);
            hideAllPaginationChrome();
            subFilterController.hideAll();
            ensureSettingsViewInflated();
            if (scrollSettingsView != null) scrollSettingsView.setVisibility(View.VISIBLE);
            if (settingsViewController != null) settingsViewController.refreshUI();
        } else {
            if (scrollSettingsView != null) scrollSettingsView.setVisibility(View.GONE);
            if (swipeRefresh != null) swipeRefresh.setVisibility(View.VISIBLE);
            if (wasEmpty) {
                if (layoutEmpty != null) layoutEmpty.setVisibility(View.VISIBLE);
                if (tvEmptyTitle != null) tvEmptyTitle.setText(R.string.empty_no_data_title);
                if (tvEmptyDesc != null) tvEmptyDesc.setText(R.string.empty_no_data_desc);
                hideAllPaginationChrome();
            } else if (paginationController.isLastPaginationVisible()) {
                paginationController.restoreIfVisible();
            }
        }

        if (layoutMainRoot != null) {
            layoutMainRoot.requestApplyInsets();
        }
    }

    private void setupListeners() {
        swipeRefresh.setOnChildScrollUpCallback((parent, child) ->
                rvGrid != null && rvGrid.canScrollVertically(-1));
        swipeRefresh.setOnRefreshListener(() -> {
            paginationController.resetPage();
            loadCurrentFeed();
        });

        paginationController.setupListeners(rvGrid);

        // 1. Folded Floating Menu Triggers (Bottom-Right FAB + Scrim)
        // 7 Menu Items
        if (menuItemMusim != null) menuItemMusim.setOnClickListener(v -> selectMenuItem(MainTab.MUSIM));
        if (menuItemAiring != null) menuItemAiring.setOnClickListener(v -> selectMenuItem(MainTab.AIRING));
        if (menuItemJadwal != null) menuItemJadwal.setOnClickListener(v -> selectMenuItem(MainTab.JADWAL));
        if (menuItemRiwayat != null) menuItemRiwayat.setOnClickListener(v -> selectMenuItem(MainTab.RIWAYAT));
        if (menuItemFavorit != null) menuItemFavorit.setOnClickListener(v -> selectMenuItem(MainTab.FAVORIT));
        if (menuItemKatalog != null) menuItemKatalog.setOnClickListener(v -> selectMenuItem(MainTab.KATALOG));
        if (menuItemGenre != null) menuItemGenre.setOnClickListener(v -> selectMenuItem(MainTab.GENRE));

        if (menuItemSettings != null) {
            menuItemSettings.setOnClickListener(v -> selectMenuItem(MainTab.PENGATURAN));
        }

        View.OnClickListener checkUpdateClick = v -> {
            HapticHelper.performClick(v);
            AppUpdateManager.getInstance().checkUpdate(this, true);
        };
        if (tvAppLogo != null) {
            tvAppLogo.setOnClickListener(checkUpdateClick);
        }
        if (ivHeaderEmblem != null) {
            ivHeaderEmblem.setOnClickListener(checkUpdateClick);
        }

        // 2. Dynamic Fluid Searchbar Transitions
        btnSearchTrigger.setOnClickListener(v -> {
            HapticHelper.performClick(v);
            expandFluidSearch();
        });

        btnCollapseSearch.setOnClickListener(v -> {
            HapticHelper.performClick(v);
            collapseFluidSearch();
        });

        // Search text watcher & debouncing
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s.toString().trim();
                btnClearSearch.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);

                if (searchDebounceRunnable != null) {
                    mainHandler.removeCallbacks(searchDebounceRunnable);
                }
                if (suppressSearchWatch) return;
                if (!q.isEmpty() && q.length() >= 2) {
                    searchDebounceRunnable = () -> performSearch(q);
                    mainHandler.postDelayed(searchDebounceRunnable, 500);
                } else if (before > 0 && q.isEmpty()) {
                    paginationController.resetPage();
                    updateTabsUI();
                    updateSubFilterUI();
                    loadCurrentFeed();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        btnClearSearch.setOnClickListener(v -> {
            HapticHelper.performClick(v);
            if (etSearch != null) etSearch.requestFocus();
            etSearch.setText("");
        });

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                String q = etSearch.getText().toString().trim();
                if (!q.isEmpty()) {
                    hideKeyboard();
                    focusGridOnNextLoad = true;
                    performSearch(q);
                }
                return true;
            }
            return false;
        });

        etSearch.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    hideKeyboard();
                    if (focusFirstGridItem()) {
                        return true;
                    }
                    if (rvGrid != null) {
                        return rvGrid.requestFocus();
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    int sel = etSearch.getSelectionStart();
                    if (sel <= 0 && btnCollapseSearch != null) {
                        btnCollapseSearch.requestFocus();
                        return true;
                    }
                } else if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    String q = etSearch.getText().toString().trim();
                    if (!q.isEmpty()) {
                        hideKeyboard();
                        focusGridOnNextLoad = true;
                        performSearch(q);
                        return true;
                    }
                }
            }
            return false;
        });

        if (btnCollapseSearch != null) {
            btnCollapseSearch.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        etSearch.requestFocus();
                        return true;
                    } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        hideKeyboard();
                        if (focusFirstGridItem()) {
                            return true;
                        }
                    } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        return true;
                    } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        if (deviceNav != null) {
                            View railSearch = findViewById(R.id.btn_search_trigger);
                            if (railSearch != null) {
                                railSearch.requestFocus();
                                return true;
                            }
                        }
                    }
                }
                return false;
            });
        }

        // 3. Contextual Action Button (Riwayat: Hapus Semua, Katalog: Reset Filter, Genre: Pilih Genre)
        TextView btnClearHistoryAll = subFilterController.getClearHistoryAllButton();
        TextView btnTokuFilter = subFilterController.getTokuFilterButton();
        TextView tvContextualTitle = subFilterController.getContextualBar() != null
                ? subFilterController.getContextualBar().findViewById(R.id.tv_contextual_title) : null;
        if (btnClearHistoryAll != null) {
            btnClearHistoryAll.setOnClickListener(v -> {
                HapticHelper.performClick(v);
                if (isTokusatsuMode ? (currentTokuTab == TokuTab.RIWAYAT) : (currentTab == MainTab.RIWAYAT)) {
                    AlertDialog dialog = new AlertDialog.Builder(this)
                            .setTitle(R.string.dialog_clear_history_title)
                            .setMessage(R.string.dialog_clear_history_msg)
                            .setPositiveButton(R.string.action_clear_all, (d, which) -> {
                                new Thread(() -> {
                                    MenatapDatabase.getInstance(this).clearAllHistory();
                                    mainHandler.post(() -> {
                                        if (isFinishing() || isDestroyed()) return;
                                        Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show();
                                        loadCurrentFeed();
                                    });
                                }).start();
                            })
                            .setNegativeButton(R.string.dialog_cancel, null)
                            .create();
                    id.shisen.app.util.SystemUiHelper.setupDialogBounds(dialog, this);
                    dialog.show();
                } else if (isTokusatsuMode && currentTokuTab == TokuTab.KATALOG) {
                    resetTokuFilterState();
                    updateTabsUI();
                    updateSubFilterUI();
                    loadCurrentFeed();
                } else if (currentTab == MainTab.KATALOG) {
                    if (subFilterController.isCatalogFilterActive()) {
                        resetCatalogFilterState();
                        updateTabsUI();
                        updateSubFilterUI();
                        loadCurrentFeed();
                    } else {
                        showCatalogFilterDialog();
                    }
                } else if (currentTab == MainTab.GENRE) {
                    showGenreSelectorDialog();
                }
            });
        }

        if (btnTokuFilter != null) {
            btnTokuFilter.setOnClickListener(v -> {
                if (isTokusatsuMode && currentTokuTab == TokuTab.KATALOG) {
                    HapticHelper.performClick(v);
                    showTokuCatalogFilterDialog(null);
                }
            });
        }

        if (tvContextualTitle != null) {
            tvContextualTitle.setOnClickListener(v -> {
                if (isTokusatsuMode && currentTokuTab == TokuTab.KATALOG) {
                    HapticHelper.performClick(v);
                    showTokuCatalogFilterDialog(null);
                } else if (currentTab == MainTab.KATALOG) {
                    HapticHelper.performClick(v);
                    showCatalogFilterDialog();
                } else if (currentTab == MainTab.GENRE) {
                    HapticHelper.performClick(v);
                    showGenreSelectorDialog();
                }
            });
        }
    }

    private void setupBackHandler() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (isSearchExpanded) {
                    collapseFluidSearch();
                    if (deviceNav != null) {
                        deviceNav.handleBackPressed();
                    }
                    return;
                }
                if (deviceNav != null && deviceNav.handleBackPressed()) {
                    return;
                }
                if (isTokusatsuMode) {
                    if (currentTokuTab != TokuTab.KATALOG) {
                        selectTokuTab(TokuTab.KATALOG);
                        if (menuItemKatalog != null && id.shisen.app.ui.player.PlayerKeys.isTv()) {
                            menuItemKatalog.requestFocus();
                        }
                        return;
                    }
                } else if (currentTab != MainTab.MUSIM) {
                    selectTab(MainTab.MUSIM);
                    if (menuItemMusim != null && id.shisen.app.ui.player.PlayerKeys.isTv()) {
                        menuItemMusim.requestFocus();
                    }
                    return;
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        });
    }

    public void toggleTokusatsuMode() {
        setTokusatsuMode(!isTokusatsuMode);
    }

    public void setTokusatsuMode(boolean enabled) {
        if (isTokusatsuMode == enabled) return;
        isTokusatsuMode = enabled;
        AppSettings.setTokusatsuMode(this, enabled);
        paginationController.resetPage();
        if (isSearchExpanded || (etSearch != null && etSearch.getText().length() > 0)) {
            collapseSearchInternal(false);
        }
        if (enabled) {
            currentTokuTab = TokuTab.KATALOG;
            selectedTokuCategory = "Semua";
            selectedTokuFormat = "ALL";
            selectedTokuStatus = "ALL";
            refreshTokuCategoriesAsync();
            updateModeUI();
            selectTokuTab(TokuTab.KATALOG);
        } else {
            currentTab = MainTab.MUSIM;
            updateModeUI();
            selectTab(MainTab.MUSIM);
        }
        id.shisen.app.util.MotionHelper.animateBadgePulse(tvCurrentMenuBadge);
    }

    private void refreshTokuCategoriesAsync() {
        TokuplayClient.getCategories(this, new TokuplayClient.Callback<List<String>>() {
            @Override
            public void onSuccess(List<String> result) {
                if (result == null || result.isEmpty()) return;
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    tokuCategories.clear();
                    tokuCategories.addAll(result);
                    if (isTokusatsuMode && currentTokuTab == TokuTab.KATALOG) {
                        updateSubFilterUI();
                    }
                });
            }

            @Override
            public void onError(Throwable t) {}
        });
    }

    private void updateModeUI() {
        if (etSearch != null) {
            etSearch.setHint(isTokusatsuMode ? R.string.toku_search_hint : R.string.menu_search);
        }
        if (tvMenuKatalog != null) {
            tvMenuKatalog.setText(isTokusatsuMode ? R.string.toku_menu_catalog : R.string.menu_catalog);
        }
        View btnSurprise = findViewById(R.id.btn_surprise_trigger);
        if (btnSurprise != null) {
            btnSurprise.setVisibility(isTokusatsuMode ? View.GONE : View.VISIBLE);
        }
        if (deviceNav != null) {
            deviceNav.updateNavigationChrome();
            deviceNav.onTabChanged(currentTab);
        }
    }

    public void selectTokuTab(TokuTab tab) {
        if (tab == null) tab = TokuTab.KATALOG;
        currentTokuTab = tab;
        paginationController.resetPage();
        pendingGridLayoutAnim = (tab != TokuTab.PENGATURAN);
        if (isSearchExpanded || (etSearch != null && etSearch.getText().length() > 0)) {
            collapseSearchInternal(false);
        }
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
        if (tab == TokuTab.PENGATURAN) {
            id.shisen.app.util.MotionHelper.animateContentSwitch(scrollSettingsView);
        } else if (id.shisen.app.ui.player.PlayerKeys.isTv() || rvGrid == null || rvGrid.getLayoutAnimation() == null) {
            id.shisen.app.util.MotionHelper.animateContentSwitch(rvGrid);
        }
    }

    public void selectMenuItem(MainTab tab) {
        if (isTokusatsuMode) {
            switch (tab) {
                case RIWAYAT:
                    selectTokuTab(TokuTab.RIWAYAT);
                    break;
                case FAVORIT:
                    selectTokuTab(TokuTab.FAVORIT);
                    break;
                case PENGATURAN:
                    selectTokuTab(TokuTab.PENGATURAN);
                    break;
                case KATALOG:
                    if (currentTokuTab == TokuTab.KATALOG) {
                        if (deviceNav != null) {
                            deviceNav.onTabChanged(tab);
                        }
                        showTokuCatalogFilterDialog(null);
                    } else {
                        selectTokuTab(TokuTab.KATALOG);
                    }
                    break;
                default:
                    break;
            }
            return;
        }
        if (tab == MainTab.GENRE) {
            if (deviceNav != null) {
                deviceNav.handleBackPressed();
            }
            showGenreSelectorDialog();
            return;
        }
        if (tab == MainTab.KATALOG && currentTab == MainTab.KATALOG) {
            if (deviceNav != null) {
                deviceNav.onTabChanged(tab);
            }
            showCatalogFilterDialog();
            return;
        }
        selectTab(tab);
    }

    private void ensureSettingsViewInflated() {
        if (scrollSettingsView == null && stubSettingsView != null) {
            scrollSettingsView = stubSettingsView.inflate();
            stubSettingsView = null;
        }
        if (scrollSettingsView != null && settingsViewController == null) {
            settingsViewController = new SettingsViewController(this, scrollSettingsView);
        }
        if (layoutMainRoot != null && scrollSettingsView != null) {
            layoutMainRoot.requestApplyInsets();
        }
    }

    private void selectTab(MainTab tab) {
        currentTab = tab;
        paginationController.resetPage();
        pendingGridLayoutAnim = (tab != MainTab.PENGATURAN);
        if (isSearchExpanded || (etSearch != null && etSearch.getText().length() > 0)) {
            collapseSearchInternal(false);
        }
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
        if (tab == MainTab.PENGATURAN) {
            id.shisen.app.util.MotionHelper.animateContentSwitch(scrollSettingsView);
        } else if (id.shisen.app.ui.player.PlayerKeys.isTv() || rvGrid == null || rvGrid.getLayoutAnimation() == null) {
            id.shisen.app.util.MotionHelper.animateContentSwitch(rvGrid);
        }
    }

    private void updateTabsUI() {
        if (deviceNav != null) {
            deviceNav.onTabChanged(currentTab);
        }
        if (tvCurrentMenuBadge != null) {
            String badge = "";
            if (isTokusatsuMode) {
                switch (currentTokuTab) {
                    case RIWAYAT: badge = getString(R.string.badge_history); break;
                    case FAVORIT: badge = getString(R.string.badge_favorites); break;
                    case PENGATURAN: badge = getString(R.string.menu_settings); break;
                    case KATALOG:
                    default:
                        badge = getString(R.string.toku_badge_catalog);
                        break;
                }
            } else {
                switch (currentTab) {
                    case MUSIM: badge = getString(R.string.badge_this_season); break;
                    case AIRING: badge = getString(R.string.badge_airing); break;
                    case JADWAL: badge = getString(R.string.badge_schedule); break;
                    case RIWAYAT: badge = getString(R.string.badge_history); break;
                    case FAVORIT: badge = getString(R.string.badge_favorites); break;
                    case KATALOG: badge = getString(R.string.badge_catalog); break;
                    case GENRE: badge = getString(R.string.badge_genre); break;
                    case PENGATURAN: badge = getString(R.string.menu_settings); break;
                }
            }
            tvCurrentMenuBadge.setText(badge);
        }
    }

    // --- DYNAMIC FLUID SEARCHBOX LOGIC ---

    private void expandFluidSearch() {
        if (isSearchExpanded) return;
        isSearchExpanded = true;
        if (deviceNav != null) deviceNav.onTabChanged(currentTab);

        layoutTopNormal.animate().cancel();
        layoutTopNormal.animate()
                .alpha(0f)
                .setDuration(150)
                .withEndAction(() -> layoutTopNormal.setVisibility(View.GONE))
                .start();

        layoutTopSearchFluid.animate().cancel();
        layoutTopSearchFluid.setVisibility(View.VISIBLE);
        layoutTopSearchFluid.setAlpha(0f);
        if (id.shisen.app.util.MotionHelper.isLiquidGlassMotionActive(this)) {
            layoutTopSearchFluid.setScaleX(0.94f);
            layoutTopSearchFluid.animate()
                    .alpha(1.0f)
                    .scaleX(1.0f)
                    .setDuration(420L)
                    .setInterpolator(id.shisen.app.util.MotionHelper.LIQUID_SPRING)
                    .withLayer()
                    .start();
            View searchBox = id.shisen.app.ui.player.PlayerKeys.isTv()
                    ? findViewById(R.id.layout_search_input_box)
                    : ((layoutTopSearchFluid instanceof ViewGroup && ((ViewGroup) layoutTopSearchFluid).getChildCount() > 1)
                            ? ((ViewGroup) layoutTopSearchFluid).getChildAt(1)
                            : layoutTopSearchFluid);
            View sheenTarget = searchBox != null ? searchBox : layoutTopSearchFluid;
            sheenTarget.post(() -> id.shisen.app.util.MotionHelper.playGlassSheen(sheenTarget, true));
        } else {
            layoutTopSearchFluid.setScaleX(1.0f);
            layoutTopSearchFluid.animate().alpha(1.0f).setDuration(200).start();
        }

        etSearch.requestFocus();
        mainHandler.postDelayed(this::showKeyboard, 100);
    }

    public void collapseFluidSearch() {
        collapseSearchInternal(true);
    }

    private void collapseSearchInternal(boolean reloadIfCleared) {
        if (searchDebounceRunnable != null) {
            mainHandler.removeCallbacks(searchDebounceRunnable);
        }
        boolean wasExpanded = isSearchExpanded;
        isSearchExpanded = false;
        hideKeyboard();

        String prevQuery = etSearch != null ? etSearch.getText().toString().trim() : "";
        if (etSearch != null && etSearch.getText().length() > 0) {
            suppressSearchWatch = true;
            etSearch.setText("");
            suppressSearchWatch = false;
        }

        if (wasExpanded && layoutTopSearchFluid != null && layoutTopNormal != null) {
            layoutTopSearchFluid.animate().cancel();
            layoutTopSearchFluid.animate()
                    .alpha(0f)
                    .setDuration(150)
                    .withEndAction(() -> {
                        layoutTopSearchFluid.setVisibility(View.GONE);
                        layoutTopSearchFluid.setScaleX(1.0f);
                    })
                    .start();

            layoutTopNormal.animate().cancel();
            layoutTopNormal.setVisibility(View.VISIBLE);
            layoutTopNormal.setAlpha(0f);
            layoutTopNormal.animate().alpha(1.0f).setDuration(200).start();
        }

        if (reloadIfCleared && !prevQuery.isEmpty()) {
            paginationController.resetPage();
            updateTabsUI();
            updateSubFilterUI();
            loadCurrentFeed();
        }
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && getCurrentFocus() != null) {
            imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        }
    }

    // --- CONTEXTUAL SUB-FILTER BAR (Tatap Parity) ---

    private void updateSubFilterUI() {
        subFilterController.updateSubFilterUI(null);
    }

    private void resetTokuFilterState() {
        selectedTokuCategory = "Semua";
        selectedTokuFormat = "ALL";
        selectedTokuStatus = "ALL";
        paginationController.resetPage();
    }

    private void showTokuCatalogFilterDialog(String initialSection) {
        CatalogFilterDialogs.showTokuCatalogFilterDialog(this, initialSection);
    }

    private void resetCatalogFilterState() {
        filterCatalogSort = "popularity";
        filterCatalogYear = "";
        filterCatalogSeason = "";
        filterCatalogMonth = "";
        filterCatalogType = "";
        filterCatalogStatus = "";
        paginationController.resetPage();
    }

    /* package */ void setupDialogWindowBounds(Dialog dialog) {
        SystemUiHelper.setupCustomDialogBounds(dialog, this);
    }

    private void showCatalogFilterDialog() {
        CatalogFilterDialogs.showCatalogFilterDialog(this);
    }

    private void showGenreSelectorDialog() {
        CatalogFilterDialogs.showGenreSelectorDialog(this);
    }

    private void setGenreFilter(String title) {
        selectedGenre = title;
        currentTab = MainTab.GENRE;
        paginationController.resetPage();
        if (id.shisen.app.ui.player.PlayerKeys.isTv()) focusGridOnNextLoad = true;
        updateTabsUI();
        updateSubFilterUI();
        loadCurrentFeed();
    }

    /* package */ TextView createSubFilterChip(String text, boolean isSelected) {
        return subFilterController.createSubFilterChip(text, isSelected);
    }

    /* package */ void setLoading(boolean loading) {
        pbLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (!loading) {
            swipeRefresh.setRefreshing(false);
        }
    }

    private void hideAllPaginationChrome() {
        paginationController.hideAllPaginationChrome();
    }

    private void updatePaginationUI(int currentCount, int pageSize, boolean hasNextPage) {
        paginationController.updatePaginationUI(currentCount, pageSize, hasNextPage);
    }

    private String getCurrentCacheKey() {
        return getCacheKeyForPage(paginationController.getCurrentPage());
    }

    private String getCacheKeyForPage(int page) {
        String searchQuery = etSearch != null ? etSearch.getText().toString().trim() : "";
        return feedCoordinator.buildCacheKey(
                isTokusatsuMode,
                currentTab,
                searchQuery,
                page,
                AppSettings.isSafeMode(this),
                selectedAiringLane,
                selectedDayOfWeek,
                filterCatalogSort,
                filterCatalogYear,
                filterCatalogSeason,
                filterCatalogMonth,
                filterCatalogType,
                filterCatalogStatus,
                selectedGenre);
    }

    private void renderFeedList(List<Anime> rawList, boolean hasNextPage, int pageSize) {
        final List<Anime> result = AppSettings.filterSafe(this, rawList);
        syncAdapterLayoutMode(false);
        if (result != null && !result.isEmpty()) {
            layoutEmpty.setVisibility(View.GONE);
            rvGrid.setVisibility(View.VISIBLE);

            if (shouldShowHero()) {
                Anime hero = result.get(0);
                List<Anime> gridList = (result.size() > 1) ? result.subList(1, result.size()) : new ArrayList<>();
                gridAdapter.updateFeed(hero, gridList);
            } else {
                gridAdapter.updateFeed(null, result);
            }
            if (pendingGridLayoutAnim) {
                pendingGridLayoutAnim = false;
                if (rvGrid != null && !id.shisen.app.ui.player.PlayerKeys.isTv()
                        && !id.shisen.app.util.MotionHelper.isReducedMotion(this)
                        && rvGrid.getLayoutAnimation() != null) {
                    rvGrid.animate().cancel();
                    rvGrid.setAlpha(1f);
                    rvGrid.setTranslationY(0f);
                    rvGrid.scheduleLayoutAnimation();
                }
            }

            if (currentTab != MainTab.JADWAL) {
                updatePaginationUI(result.size(), pageSize, hasNextPage);
            } else {
                paginationController.setLastPaginationVisible(false);
                hideAllPaginationChrome();
            }
            applyPendingTvFocus(true);
        } else {
            pendingGridLayoutAnim = false;
            paginationController.setLastPaginationVisible(false);
            gridAdapter.updateFeed(null, new ArrayList<>());
            layoutEmpty.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.empty_no_data_title);
            tvEmptyDesc.setText(R.string.empty_no_data_desc);
            hideAllPaginationChrome();
            applyPendingTvFocus(false);
        }
    }

    /* package */ void loadCurrentFeed() {
        final int reqSeq = ++feedLoadSeq;
        boolean isSettings = isTokusatsuMode ? (currentTokuTab == TokuTab.PENGATURAN) : (currentTab == MainTab.PENGATURAN);
        if (isSettings) {
            setLoading(false);
            if (swipeRefresh != null) swipeRefresh.setVisibility(View.GONE);
            hideAllPaginationChrome();
            subFilterController.hideAll();
            ensureSettingsViewInflated();
            if (scrollSettingsView != null) scrollSettingsView.setVisibility(View.VISIBLE);
            if (settingsViewController != null) settingsViewController.refreshUI();
            return;
        }

        if (scrollSettingsView != null) scrollSettingsView.setVisibility(View.GONE);
        if (swipeRefresh != null) swipeRefresh.setVisibility(View.VISIBLE);

        String searchQuery = etSearch.getText().toString().trim();
        final int page = paginationController.getCurrentPage();
        if (!searchQuery.isEmpty()) {
            performSearch(searchQuery, page);
            return;
        }

        final String cacheKey = getCurrentCacheKey();
        if (cacheKey != null) {
            FeedCache.CachePayload cached = FeedCache.getInstance(this).getMemoryImmediate(cacheKey);
            if (cached != null && !cached.items.isEmpty()) {
                renderFeedList(cached.items, cached.hasNextPage, currentTab == MainTab.MUSIM ? 35 : 40);
                boolean needsRevalidate = swipeRefresh.isRefreshing() || FeedCache.isRevalidationNeeded(cached);
                if (!needsRevalidate) {
                    swipeRefresh.setRefreshing(false);
                    return;
                }
                dispatchCurrentTabFeed(reqSeq, cacheKey, true);
                return;
            }
            setLoading(true);
            final boolean isRefresh = swipeRefresh.isRefreshing();
            FeedCache.getInstance(this).getDiskAsync(cacheKey, diskPayload -> mainHandler.post(() -> {
                if (reqSeq != feedLoadSeq || isFinishing() || isDestroyed()) return;
                if (diskPayload != null && !diskPayload.items.isEmpty()) {
                    renderFeedList(diskPayload.items, diskPayload.hasNextPage, currentTab == MainTab.MUSIM ? 35 : 40);
                    boolean needsRevalidate = isRefresh || FeedCache.isRevalidationNeeded(diskPayload);
                    if (!needsRevalidate) {
                        setLoading(false);
                        return;
                    }
                    dispatchCurrentTabFeed(reqSeq, cacheKey, true);
                } else {
                    dispatchCurrentTabFeed(reqSeq, cacheKey, false);
                }
            }));
            return;
        }

        setLoading(true);
        dispatchCurrentTabFeed(reqSeq, null, false);
    }

    private void dispatchCurrentTabFeed(int reqSeq, String cacheKey, boolean hasStaleData) {
        final int page = paginationController.getCurrentPage();
        if (reqSeq != feedLoadSeq) return;
        if (isTokusatsuMode) {
            if (currentTokuTab == TokuTab.RIWAYAT) {
                loadHistoryFeed(reqSeq);
                return;
            }
            if (currentTokuTab == TokuTab.FAVORIT) {
                loadFavoritesFeed(reqSeq);
                return;
            }
            TokuplayClient.getCatalogFiltered(this, selectedTokuCategory, selectedTokuFormat, selectedTokuStatus, page, new TokuplayClient.Callback<List<Anime>>() {
                @Override
                public void onSuccess(List<Anime> items) {
                    boolean hasNext = items != null && items.size() >= 150;
                    mainHandler.post(() -> {
                        if (reqSeq != feedLoadSeq || !isTokusatsuMode || currentTokuTab != TokuTab.KATALOG || isFinishing() || isDestroyed()) return;
                        setLoading(false);
                        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                        renderFeedList(items != null ? items : new ArrayList<>(), hasNext, 150);
                    });
                }

                @Override
                public void onError(Throwable t) {
                    mainHandler.post(() -> {
                        if (reqSeq != feedLoadSeq || !isTokusatsuMode || currentTokuTab != TokuTab.KATALOG || isFinishing() || isDestroyed()) return;
                        setLoading(false);
                        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                        Toast.makeText(MainActivity.this, R.string.error_load_tokusatsu, Toast.LENGTH_SHORT).show();
                        renderFeedList(new ArrayList<>(), false, 150);
                    });
                }
            });
            return;
        }
        if (currentTab == MainTab.MUSIM) {
            subFilterController.showContextualBarForFeed(currentTab, selectedGenre);
            if (page == 1) {
                loadMergedPageOne(getString(R.string.error_load_season, ""), true, 35, cacheKey, hasStaleData, reqSeq,
                        cb -> AniListClient.getCurrentSeasonAiring(1, 35, cb),
                        cb -> MiruroClient.browseAnime(35, new MiruroClient.Callback<List<Anime>>() {
                            @Override public void onSuccess(List<Anime> r) { cb.onSuccess(r); }
                            @Override public void onError(Throwable t) { cb.onError(t); }
                        }));
            } else {
                AniListClient.getCurrentSeasonAiring(page, 35,
                        createPagedCallback(getString(R.string.error_load_season, ""), true, 35, cacheKey, hasStaleData, reqSeq));
            }
            return;
        }

        switch (currentTab) {
            case AIRING:
                subFilterController.showContextualBarForFeed(currentTab, selectedGenre);
                if (page == 1) {
                    loadMergedPageOne(getString(R.string.error_load_airing), false, 35, cacheKey, hasStaleData, reqSeq,
                            cb -> AniListClient.getMasihTayangDualLane(1, 35, selectedAiringLane, cb),
                            cb -> MiruroClient.browseAnime(35, new MiruroClient.Callback<List<Anime>>() {
                                @Override public void onSuccess(List<Anime> r) { cb.onSuccess(r); }
                                @Override public void onError(Throwable t) { cb.onError(t); }
                            }));
                } else {
                    AniListClient.getMasihTayangDualLane(page, 35, selectedAiringLane,
                            createPagedCallback(getString(R.string.error_load_airing), false, 35, cacheKey, hasStaleData, reqSeq));
                }
                break;
            case JADWAL:
                subFilterController.showContextualBarForFeed(currentTab, selectedGenre);
                hideAllPaginationChrome();
                AniListClient.getSchedule(selectedDayOfWeek, createCallback(getString(R.string.error_load_schedule), 100, cacheKey, hasStaleData, reqSeq));
                break;
            case RIWAYAT:
                feedCoordinator.loadLocalCollectionFeed(true, reqSeq, page);
                break;
            case FAVORIT:
                feedCoordinator.loadLocalCollectionFeed(false, reqSeq, page);
                break;
            case KATALOG:
                subFilterController.showContextualBarForFeed(currentTab, selectedGenre);
                if (page == 1 && !subFilterController.isCatalogFilterActive()) {
                    loadMergedPageOne(getString(R.string.error_load_catalog), false, 40, cacheKey, hasStaleData, reqSeq,
                            cb -> AniListClient.getCatalogCrossFiltered(
                                    filterCatalogSort, filterCatalogYear, filterCatalogSeason, filterCatalogMonth,
                                    filterCatalogType, filterCatalogStatus, 1, 40, cb),
                            cb -> MiruroClient.browseAnime(40, new MiruroClient.Callback<List<Anime>>() {
                                @Override public void onSuccess(List<Anime> r) { cb.onSuccess(r); }
                                @Override public void onError(Throwable t) { cb.onError(t); }
                            }));
                } else {
                    AniListClient.getCatalogCrossFiltered(
                            filterCatalogSort, filterCatalogYear, filterCatalogSeason, filterCatalogMonth,
                            filterCatalogType, filterCatalogStatus, page, 40,
                            createPagedCallback(getString(R.string.error_load_catalog), false, 40, cacheKey, hasStaleData, reqSeq)
                    );
                }
                break;
            case GENRE:
                subFilterController.showContextualBarForFeed(currentTab, selectedGenre);
                if (!AppSettings.isSafeQuery(this, selectedGenre)) {
                    setLoading(false);
                    displayResults(reqSeq, new ArrayList<>(), getString(R.string.empty_safemode_title), getString(R.string.empty_safemode_desc), 40, false, false);
                    break;
                }
                if (page == 1) {
                    loadMergedPageOne(getString(R.string.error_load_genre, selectedGenre), false, 40, cacheKey, hasStaleData, reqSeq,
                            cb -> AniListClient.getByGenre(selectedGenre, 1, 40, cb),
                            cb -> HiAnimeClient.browseByGenre(getGenreSlug(selectedGenre), 1, new HiAnimeClient.Callback<List<Anime>>() {
                                @Override public void onSuccess(List<Anime> r) { cb.onSuccess(r); }
                                @Override public void onError(Throwable t) { cb.onError(t); }
                            }));
                } else {
                    AniListClient.getByGenre(selectedGenre, page, 40, new AniListClient.PagedCallback<List<Anime>>() {
                        @Override
                        public void onSuccess(List<Anime> result, boolean hasNextPage, int total) {
                            if (result != null && !result.isEmpty()) {
                                if (cacheKey != null) {
                                    FeedCache.getInstance(MainActivity.this).put(cacheKey, result, hasNextPage, total);
                                }
                                displayResults(reqSeq, result, getString(R.string.empty_no_data_title), getString(R.string.empty_no_data_desc), 40, hasNextPage, hasStaleData);
                            } else {
                                browseGenreHiAnime(selectedGenre, page, cacheKey, hasStaleData, reqSeq);
                            }
                        }

                        @Override
                        public void onError(Throwable t) {
                            browseGenreHiAnime(selectedGenre, page, cacheKey, hasStaleData, reqSeq);
                        }
                    });
                }
                break;
            default:
                break;
        }
    }

    private void browseGenreHiAnime(String genre, int page, String cacheKey, boolean hasStaleData, int reqSeq) {
        AniListClient.Callback<List<Anime>> cb = createCallback(getString(R.string.error_load_genre, genre), 40, cacheKey, hasStaleData, reqSeq);
        HiAnimeClient.browseByGenre(getGenreSlug(genre), page, new HiAnimeClient.Callback<List<Anime>>() {
            @Override
            public void onSuccess(List<Anime> result) {
                cb.onSuccess(result);
            }

            @Override
            public void onError(Throwable t) {
                cb.onError(t);
            }
        });
    }

    private String getGenreSlug(String genreTitle) {
        return CatalogFilterDialogs.getGenreSlug(genreTitle);
    }

    private void performSearch(String query) {
        paginationController.resetPage();
        performSearch(query, 1);
    }

    private void performSearch(String query, int page) {
        if (searchDebounceRunnable != null) {
            mainHandler.removeCallbacks(searchDebounceRunnable);
        }
        final int reqSeq = ++feedLoadSeq;
        if (scrollSettingsView != null) scrollSettingsView.setVisibility(View.GONE);
        if (swipeRefresh != null) swipeRefresh.setVisibility(View.VISIBLE);

        tvCurrentMenuBadge.setText(getString(R.string.badge_search));
        String pageSuffix = page > 1 ? " (" + getString(R.string.page_indicator_format, page) + ")" : "";
        subFilterController.showSearchHeader(query, pageSuffix);

        if (!AppSettings.isSafeQuery(this, query)) {
            setLoading(false);
            if (query.toLowerCase().contains("hentai")) {
                displayResults(reqSeq, new ArrayList<>(), getString(R.string.empty_blocked_title), getString(R.string.empty_blocked_desc), 40, false, false);
            } else {
                displayResults(reqSeq, new ArrayList<>(), getString(R.string.empty_safemode_title), getString(R.string.empty_safemode_desc), 40, false, false);
            }
            return;
        }

        if (isTokusatsuMode) {
            setLoading(true);
            TokuplayClient.search(this, query, new TokuplayClient.Callback<List<Anime>>() {
                @Override
                public void onSuccess(List<Anime> items) {
                    mainHandler.post(() -> {
                        if (reqSeq != feedLoadSeq || !isTokusatsuMode || isFinishing() || isDestroyed()) return;
                        setLoading(false);
                        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                        renderFeedList(items != null ? items : new ArrayList<>(), false, 150);
                    });
                }

                @Override
                public void onError(Throwable t) {
                    mainHandler.post(() -> {
                        if (reqSeq != feedLoadSeq || !isTokusatsuMode || isFinishing() || isDestroyed()) return;
                        setLoading(false);
                        if (swipeRefresh != null) swipeRefresh.setRefreshing(false);
                        Toast.makeText(MainActivity.this, R.string.error_search_failed, Toast.LENGTH_SHORT).show();
                        renderFeedList(new ArrayList<>(), false, 150);
                    });
                }
            });
            return;
        }

        final String normalizedQ = query.toLowerCase(Locale.US).trim().replaceAll("\\s+", " ");
        final String cacheKey = "feed_search_" + normalizedQ + "_p" + page
                + "_safe" + (AppSettings.isSafeMode(this) ? 1 : 0);
        FeedCache.CachePayload cached = FeedCache.getInstance(this).getMemoryImmediate(cacheKey);
        if (cached != null && !cached.items.isEmpty()) {
            renderFeedList(cached.items, cached.hasNextPage, 40);
            if (!swipeRefresh.isRefreshing() && !FeedCache.isRevalidationNeeded(cached)) {
                swipeRefresh.setRefreshing(false);
                return;
            }
            dispatchSearchNetwork(query, page, cacheKey, true, reqSeq);
            return;
        }

        setLoading(true);
        final boolean isRefresh = swipeRefresh.isRefreshing();
        FeedCache.getInstance(this).getDiskAsync(cacheKey, diskPayload -> mainHandler.post(() -> {
            if (reqSeq != feedLoadSeq || isFinishing() || isDestroyed()) return;
            if (diskPayload != null && !diskPayload.items.isEmpty()) {
                renderFeedList(diskPayload.items, diskPayload.hasNextPage, 40);
                if (!isRefresh && !FeedCache.isRevalidationNeeded(diskPayload)) {
                    setLoading(false);
                    return;
                }
                dispatchSearchNetwork(query, page, cacheKey, true, reqSeq);
            } else {
                dispatchSearchNetwork(query, page, cacheKey, false, reqSeq);
            }
        }));
    }

    private void dispatchSearchNetwork(String query, int page, String cacheKey, boolean hasStaleData, int reqSeq) {
        if (reqSeq != feedLoadSeq) return;
        if (page == 1) {
            searchDualSource(query, cacheKey, hasStaleData, reqSeq);
        } else {
            AniListClient.search(query, page, 40,
                    createPagedCallback(getString(R.string.error_search_failed), false, 40, cacheKey, hasStaleData, reqSeq));
        }
    }

    private void searchDualSource(String query, String cacheKey, boolean hasStaleData, int reqSeq) {
        feedCoordinator.searchDualSource(query, cacheKey, hasStaleData, reqSeq);
    }

    private void loadMergedPageOne(
            String errorPrefix, boolean isSeasonFormat, int pageSize,
            String cacheKey, boolean hasStaleData, int reqSeq,
            HomeFeedCoordinator.PrimaryPagedStarter primaryStarter, HomeFeedCoordinator.ExtraFeedStarter extraStarter) {
        feedCoordinator.loadMergedPageOne(errorPrefix, isSeasonFormat, pageSize, cacheKey, hasStaleData, reqSeq, primaryStarter, extraStarter);
    }

    private AniListClient.PagedCallback<List<Anime>> createPagedCallback(
            String errorPrefix, boolean isSeasonFormat, int pageSize, String cacheKey, boolean hasStaleData, int reqSeq) {
        return feedCoordinator.createPagedCallback(errorPrefix, isSeasonFormat, pageSize, cacheKey, hasStaleData, reqSeq);
    }

    private AniListClient.Callback<List<Anime>> createCallback(String errorPrefix, int pageSize, String cacheKey, boolean hasStaleData, int reqSeq) {
        return feedCoordinator.createCallback(errorPrefix, pageSize, cacheKey, hasStaleData, reqSeq);
    }

    private void loadHistoryFeed(int reqSeq) {
        feedCoordinator.loadLocalCollectionFeed(true, reqSeq, paginationController.getCurrentPage());
    }

    private void loadFavoritesFeed(int reqSeq) {
        feedCoordinator.loadLocalCollectionFeed(false, reqSeq, paginationController.getCurrentPage());
    }

    private boolean shouldShowHero() {
        if (isTokusatsuMode) return false;
        boolean isShowcase = !id.shisen.app.ui.player.PlayerKeys.isTv()
                && AppSettings.LAYOUT_SHELF.equals(AppSettings.getUiLayoutMode(this));
        boolean tabAllowed = currentTab == MainTab.MUSIM
                || (isShowcase && (currentTab == MainTab.AIRING || currentTab == MainTab.KATALOG));
        return tabAllowed && paginationController.getCurrentPage() == 1
                && (etSearch == null || etSearch.getText().toString().trim().isEmpty());
    }

    private View getActiveNavView() {
        if (isTokusatsuMode) {
            switch (currentTokuTab) {
                case RIWAYAT: return menuItemRiwayat;
                case FAVORIT: return menuItemFavorit;
                case PENGATURAN: return menuItemSettings;
                case KATALOG:
                default:
                    return menuItemKatalog;
            }
        }
        switch (currentTab) {
            case AIRING: return menuItemAiring;
            case KATALOG: return menuItemKatalog;
            case GENRE: return menuItemGenre;
            case JADWAL: return menuItemJadwal;
            case FAVORIT: return menuItemFavorit;
            case RIWAYAT: return menuItemRiwayat;
            default: return menuItemMusim;
        }
    }

    /* package */ void applyPendingTvFocus(boolean hasItems) {
        if (!focusGridOnNextLoad) return;
        focusGridOnNextLoad = false;
        if (!id.shisen.app.ui.player.PlayerKeys.isTv()) return;
        final View fallbackNav = getActiveNavView();
        if (hasItems && rvGrid != null) {
            rvGrid.postDelayed(() -> {
                if (!focusFirstGridItem() && fallbackNav != null) {
                    fallbackNav.requestFocus();
                }
            }, 150);
        } else if (fallbackNav != null) {
            fallbackNav.post(fallbackNav::requestFocus);
        }
    }

    /* package */ void displayResults(int expectedSeq, List<Anime> rawList, String emptyTitle, String emptyDesc, int pageSize, boolean hasNextPage, boolean hasStaleData) {
        if (expectedSeq != feedLoadSeq) return;
        final List<Anime> list = AppSettings.filterSafe(this, rawList);
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            boolean isSettings = isTokusatsuMode ? (currentTokuTab == TokuTab.PENGATURAN) : (currentTab == MainTab.PENGATURAN);
            if (expectedSeq != feedLoadSeq || isSettings) return;
            displayResultsPreFiltered(list, emptyTitle, emptyDesc, pageSize, hasNextPage, hasStaleData);
        });
    }

    private void displayResultsPreFiltered(List<Anime> list, String emptyTitle, String emptyDesc, int pageSize, boolean hasNextPage, boolean hasStaleData) {
        setLoading(false);
        syncAdapterLayoutMode(false);
        if (list == null || list.isEmpty()) {
            if (paginationController.getCurrentPage() > 1) {
                paginationController.decrementPage();
                Toast.makeText(MainActivity.this, R.string.toast_last_page, Toast.LENGTH_SHORT).show();
                updatePaginationUI(0, pageSize, false);
            } else if (!hasStaleData) {
                gridAdapter.updateFeed(null, new ArrayList<>());
                layoutEmpty.setVisibility(View.VISIBLE);
                tvEmptyTitle.setText(emptyTitle);
                tvEmptyDesc.setText(emptyDesc);
                hideAllPaginationChrome();
                applyPendingTvFocus(false);
            }
        } else {
            layoutEmpty.setVisibility(View.GONE);
            rvGrid.setVisibility(View.VISIBLE);
            if (shouldShowHero()) {
                Anime hero = list.get(0);
                List<Anime> gridList = (list.size() > 1) ? list.subList(1, list.size()) : new ArrayList<>();
                gridAdapter.updateFeed(hero, gridList);
            } else {
                gridAdapter.updateFeed(null, list);
            }
            if (!hasStaleData) {
                rvGrid.scrollToPosition(0);
            }
            applyPendingTvFocus(true);
            boolean isJadwal = !isTokusatsuMode && currentTab == MainTab.JADWAL;
            boolean isSinglePagePersonal = (isTokusatsuMode
                    ? (currentTokuTab == TokuTab.RIWAYAT || currentTokuTab == TokuTab.FAVORIT)
                    : (currentTab == MainTab.RIWAYAT || currentTab == MainTab.FAVORIT))
                    && paginationController.getCurrentPage() == 1 && !hasNextPage;
            if (!isJadwal && !isSinglePagePersonal) {
                updatePaginationUI(list.size(), pageSize, hasNextPage);
            } else {
                paginationController.setLastPaginationVisible(false);
                hideAllPaginationChrome();
            }
        }
    }

    private boolean isFocusInTopGridRow(View focus) {
        if (focus == null || rvGrid == null) return false;
        View parentCard = focus;
        while (parentCard != null && parentCard.getParent() != rvGrid) {
            if (parentCard.getParent() instanceof View) {
                parentCard = (View) parentCard.getParent();
            } else {
                return false;
            }
        }
        if (parentCard == null || parentCard.getParent() != rvGrid) return false;
        int pos = rvGrid.getChildAdapterPosition(parentCard);
        if (pos < 0) return false;
        if (gridAdapter != null && gridAdapter.getItemViewType(0) == AnimeAdapter.VIEW_TYPE_HERO) {
            return pos == 0;
        }
        return pos < calculateGridSpan();
    }

    private boolean focusTopBarControl() {
        View[] candidates = {
                paginationController.getBtnNextPage(),
                paginationController.getBtnPrevPage(),
                subFilterController.getTokuFilterButton(),
                subFilterController.getClearHistoryAllButton()
        };
        for (View v : candidates) {
            if (v != null && v.isShown() && v.isFocusable() && v.requestFocus()) {
                return true;
            }
        }
        return false;
    }

    private boolean isViewInside(View child, View container) {
        for (View cur = child; cur != null; cur = (cur.getParent() instanceof View) ? (View) cur.getParent() : null) {
            if (cur == container) return true;
        }
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            View focus = getCurrentFocus();

            if (isSearchExpanded) {
                // Dari search box atau collapse button, D-Pad Down langsung beralih ke konten anime
                if (focus == etSearch || focus == btnCollapseSearch || focus == btnClearSearch) {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        hideKeyboard();
                        if (focusFirstGridItem()) {
                            return true;
                        }
                        if (rvGrid != null) {
                            return rvGrid.requestFocus();
                        }
                    } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        // Di atas search box tidak ada elemen lain; tahan fokus agar tidak crash/terlempar
                        return true;
                    }
                }
                // Dari item baris paling atas di anime grid, D-Pad Up kembali ke search box
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && isFocusInTopGridRow(focus)) {
                    if (etSearch != null && etSearch.requestFocus()) {
                        return true;
                    }
                }
            } else if (id.shisen.app.ui.player.PlayerKeys.isTv()) {
                // Pastikan Hero/grid baris atas mudah naik ke pagination/topbar & turun kembali ke konten
                HorizontalScrollView scrollSubFilters = subFilterController.getScrollSubFilters();
                LinearLayout layoutSubChips = subFilterController.getLayoutSubChips();
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    boolean subVisible = scrollSubFilters != null && scrollSubFilters.getVisibility() == View.VISIBLE
                            && layoutSubChips != null && layoutSubChips.getChildCount() > 0;
                    if (isFocusInTopGridRow(focus)) {
                        if (!subVisible && focusTopBarControl()) {
                            return true;
                        }
                    } else if (subVisible && isViewInside(focus, layoutSubChips)) {
                        if (focusTopBarControl()) {
                            return true;
                        }
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (focus == paginationController.getBtnPrevPage()
                            || focus == paginationController.getBtnNextPage()
                            || focus == subFilterController.getTokuFilterButton()
                            || focus == subFilterController.getClearHistoryAllButton()) {
                        if (scrollSubFilters != null && scrollSubFilters.getVisibility() == View.VISIBLE
                                && layoutSubChips != null && layoutSubChips.getChildCount() > 0) {
                            for (int i = 0; i < layoutSubChips.getChildCount(); i++) {
                                View chip = layoutSubChips.getChildAt(i);
                                if (chip != null && chip.isFocusable() && chip.requestFocus()) {
                                    return true;
                                }
                            }
                        }
                        if (focusFirstGridItem()) {
                            return true;
                        }
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    public void onSafeModeChanged(boolean isSafeMode) {
        AniListClient.setSafeModeEnabled(isSafeMode);
        swipeRefresh.setRefreshing(true);
        loadCurrentFeed();
    }

    /* package */ void applyMotionPreference() {
        if (rvGrid == null || id.shisen.app.ui.player.PlayerKeys.isTv()) return;
        if (id.shisen.app.util.MotionHelper.isReducedMotion(this)) {
            rvGrid.setLayoutAnimation(null);
        } else if (rvGrid.getLayoutAnimation() == null) {
            rvGrid.setLayoutAnimation(android.view.animation.AnimationUtils.loadLayoutAnimation(
                    this, R.anim.layout_anim_grid_stagger));
        }
    }

    /* package */ void openSettingsDialog(boolean focusTheme) {
        selectMenuItem(MainTab.PENGATURAN);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == AppUpdateManager.REQUEST_CODE_INSTALL_PERMISSION) {
            AppUpdateManager.getInstance().onInstallPermissionResult(this);
        }
    }
}
