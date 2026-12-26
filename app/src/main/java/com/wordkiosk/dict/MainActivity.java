package com.wordkiosk.dict;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final String HISTORY_PREFS = "word_kiosk_history";
    private static final String KEY_HISTORY_DICT = "recent_words";
    private static final String KEY_HISTORY_WIKI = "recent_wiki";
    private static final int MAX_HISTORY = 15;

    private static final int MODE_DICT = 0;
    private static final int MODE_WIKI = 1;

    private int currentMode = MODE_DICT;

    private KioskManager kioskManager;
    private DictionaryClient dictionaryClient;
    private EncyclopediaClient encyclopediaClient;
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final String THEME_PREFS = "word_kiosk_theme";
    private static final String KEY_DARK_THEME = "dark_theme";
    private boolean isDarkTheme = false;

    private LinearLayout rootLayout;
    private LinearLayout headerLayout;
    private LinearLayout tabsLayout;
    private LinearLayout searchSectionLayout;
    private LinearLayout searchBoxLayout;
    private TextView btnThemeToggle;

    private TextView tvAppTitle;
    private TextView tvLockBadge;
    private TextView tabDict;
    private TextView tabWiki;
    private EditText etSearch;
    private TextView btnClear;
    private Button btnSearch;
    private LinearLayout layoutRecentContainer;
    private LinearLayout layoutRecentChips;
    private TextView btnClearHistory;
    private LinearLayout layoutLoading;
    private TextView tvLoadingText;
    private LinearLayout layoutMessage;
    private TextView tvMessageIcon;
    private TextView tvMessageTitle;
    private TextView tvMessageSub;
    private ScrollView scrollResult;
    private LinearLayout layoutResultContent;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private MediaPlayer mediaPlayer;

    // 5-tap admin gesture tracker
    private int titleTapCount = 0;
    private long firstTapTime = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        isDarkTheme = getSharedPreferences(THEME_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_DARK_THEME, false);
        setTheme(isDarkTheme ? R.style.AppThemeDark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        kioskManager = new KioskManager(this);
        dictionaryClient = new DictionaryClient(this);
        encyclopediaClient = new EncyclopediaClient(this);

        bindViews();
        applyThemeColors();
        initTts();
        setupListeners();
        switchMode(MODE_DICT);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (kioskManager.isDeviceOwner() && kioskManager.isKioskEnabledPref()) {
            kioskManager.enableKioskMode(this);
        }
        updateLockBadge();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releaseMediaPlayer();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        searchExecutor.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (kioskManager.isDeviceOwner() && kioskManager.isKioskEnabledPref()) {
            if (etSearch.getText().length() > 0) {
                etSearch.setText("");
                etSearch.requestFocus();
            }
            return;
        }
        super.onBackPressed();
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.rootLayout);
        headerLayout = findViewById(R.id.headerLayout);
        tabsLayout = findViewById(R.id.tabsLayout);
        searchSectionLayout = findViewById(R.id.searchSectionLayout);
        searchBoxLayout = findViewById(R.id.searchBoxLayout);
        btnThemeToggle = findViewById(R.id.btnThemeToggle);
        tvAppTitle = findViewById(R.id.tvAppTitle);
        tvLockBadge = findViewById(R.id.tvLockBadge);
        tabDict = findViewById(R.id.tabDict);
        tabWiki = findViewById(R.id.tabWiki);
        etSearch = findViewById(R.id.etSearch);
        btnClear = findViewById(R.id.btnClear);
        btnSearch = findViewById(R.id.btnSearch);
        layoutRecentContainer = findViewById(R.id.layoutRecentContainer);
        layoutRecentChips = findViewById(R.id.layoutRecentChips);
        btnClearHistory = findViewById(R.id.btnClearHistory);
        layoutLoading = findViewById(R.id.layoutLoading);
        tvLoadingText = findViewById(R.id.tvLoadingText);
        layoutMessage = findViewById(R.id.layoutMessage);
        tvMessageIcon = findViewById(R.id.tvMessageIcon);
        tvMessageTitle = findViewById(R.id.tvMessageTitle);
        tvMessageSub = findViewById(R.id.tvMessageSub);
        scrollResult = findViewById(R.id.scrollResult);
        layoutResultContent = findViewById(R.id.layoutResultContent);
    }

    private void applyThemeColors() {
        if (isDarkTheme) {
            rootLayout.setBackgroundColor(Color.parseColor("#111827"));
            headerLayout.setBackgroundColor(Color.parseColor("#090D16"));
            tabsLayout.setBackgroundColor(Color.parseColor("#090D16"));
            searchSectionLayout.setBackgroundColor(Color.parseColor("#090D16"));
            searchBoxLayout.setBackgroundResource(R.drawable.bg_search_box_dark);
            etSearch.setTextColor(Color.parseColor("#F1F5F9"));
            etSearch.setHintTextColor(Color.parseColor("#64748B"));
            layoutRecentContainer.setBackgroundColor(Color.parseColor("#1E293B"));
            tvLoadingText.setTextColor(Color.parseColor("#94A3B8"));
            tvMessageTitle.setTextColor(Color.parseColor("#F1F5F9"));
            tvMessageSub.setTextColor(Color.parseColor("#94A3B8"));
            btnThemeToggle.setText("☀️");
            btnThemeToggle.setBackgroundColor(Color.parseColor("#1E293B"));
        } else {
            rootLayout.setBackgroundColor(Color.parseColor("#F4F6F9"));
            headerLayout.setBackgroundColor(Color.parseColor("#1B365D"));
            tabsLayout.setBackgroundColor(Color.parseColor("#1B365D"));
            searchSectionLayout.setBackgroundColor(Color.parseColor("#1B365D"));
            searchBoxLayout.setBackgroundResource(R.drawable.bg_search_box);
            etSearch.setTextColor(Color.parseColor("#111827"));
            etSearch.setHintTextColor(Color.parseColor("#9CA3AF"));
            layoutRecentContainer.setBackgroundColor(Color.parseColor("#FFFFFF"));
            tvLoadingText.setTextColor(Color.parseColor("#4B5563"));
            tvMessageTitle.setTextColor(Color.parseColor("#111827"));
            tvMessageSub.setTextColor(Color.parseColor("#4B5563"));
            btnThemeToggle.setText("🌙");
            btnThemeToggle.setBackgroundColor(Color.parseColor("#2A4A78"));
        }
    }

    private void initTts() {
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    int res = tts.setLanguage(Locale.US);
                    ttsReady = (res != TextToSpeech.LANG_MISSING_DATA
                            && res != TextToSpeech.LANG_NOT_SUPPORTED);
                }
            }
        });
    }

    private void setupListeners() {
        btnThemeToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(THEME_PREFS, Context.MODE_PRIVATE)
                        .edit().putBoolean(KEY_DARK_THEME, !isDarkTheme).apply();
                recreate();
            }
        });
        tabDict.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentMode != MODE_DICT) {
                    switchMode(MODE_DICT);
                }
            }
        });

        tabWiki.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentMode != MODE_WIKI) {
                    switchMode(MODE_WIKI);
                }
            }
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                btnClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        etSearch.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    triggerSearch(etSearch.getText().toString());
                    return true;
                }
                return false;
            }
        });

        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                etSearch.setText("");
                etSearch.requestFocus();
                showKeyboard();
            }
        });

        btnSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerSearch(etSearch.getText().toString());
            }
        });

        btnClearHistory.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearHistory();
            }
        });

        // Admin trigger 1: Tap title 5 times within 3 seconds
        tvAppTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - firstTapTime > 3000) {
                    titleTapCount = 1;
                    firstTapTime = now;
                } else {
                    titleTapCount++;
                    if (titleTapCount >= 5) {
                        titleTapCount = 0;
                        showAdminPinDialog();
                    }
                }
            }
        });

        // Admin trigger 2: Long press lock badge
        tvLockBadge.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showAdminPinDialog();
                return true;
            }
        });
    }

    private void switchMode(int mode) {
        currentMode = mode;
        etSearch.setText("");
        if (mode == MODE_DICT) {
            tabDict.setBackgroundResource(R.drawable.bg_btn_primary);
            tabDict.setTextColor(Color.WHITE);
            tabWiki.setBackgroundColor(Color.parseColor(isDarkTheme ? "#1E293B" : "#26436E"));
            tabWiki.setTextColor(Color.parseColor("#CBD5E1"));
            etSearch.setHint(R.string.search_hint_dict);
            showMessage("📖", "영어 단어 검색",
                    "위 검색창에 영어 단어를 입력하면\n한국어 뜻과 영어 정의, 예문, 발음을 보여줍니다.");
        } else {
            tabWiki.setBackgroundResource(R.drawable.bg_btn_primary);
            tabWiki.setTextColor(Color.WHITE);
            tabDict.setBackgroundColor(Color.parseColor(isDarkTheme ? "#1E293B" : "#26436E"));
            tabDict.setTextColor(Color.parseColor("#CBD5E1"));
            etSearch.setHint(R.string.search_hint_wiki);
            showMessage("📚", "백과사전 검색",
                    "공부하다 모르는 개념, 과학·역사 용어, 인물을 검색하세요.\n한국어/영어 위키백과에서 핵심 설명을 보여줍니다.");
        }
        renderRecentHistory();
    }

    private void updateLockBadge() {
        if (kioskManager.isDeviceOwner()) {
            tvLockBadge.setVisibility(View.VISIBLE);
            if (kioskManager.isKioskEnabledPref()) {
                tvLockBadge.setText("🔒 잠금 중");
                tvLockBadge.setTextColor(Color.parseColor("#6EE7B7"));
            } else {
                tvLockBadge.setText("🔓 잠금 해제됨");
                tvLockBadge.setTextColor(Color.parseColor("#FCD34D"));
            }
        } else {
            tvLockBadge.setVisibility(View.GONE);
        }
    }

    // ==================== Search Dispatch ====================

    private void triggerSearch(String raw) {
        final String query = raw == null ? "" : raw.trim();
        if (query.isEmpty()) {
            Toast.makeText(this,
                    currentMode == MODE_DICT ? "검색할 영어 단어를 입력해 주세요." : "검색할 용어나 개념을 입력해 주세요.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        etSearch.setText(query);
        etSearch.setSelection(query.length());
        hideKeyboard();

        if (currentMode == MODE_DICT) {
            searchDictionary(query);
        } else {
            searchEncyclopedia(query);
        }
    }

    private void searchDictionary(final String query) {
        showLoading("영어 단어를 검색하는 중...");
        searchExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final DictionaryClient.WordResult result = dictionaryClient.lookup(query);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (currentMode != MODE_DICT) return;
                            if (result.hasAnyData()) {
                                addToHistory(query);
                                renderDictionaryResult(result);
                            } else {
                                showMessage("🔍", "단어를 찾을 수 없습니다",
                                        "'" + query + "'에 대한 검색 결과가 없습니다.\n철자를 다시 확인해 주세요.");
                            }
                        }
                    });
                } catch (DictionaryClient.NetworkUnavailableException e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            showMessage("📶", "인터넷 연결을 확인해 주세요",
                                    "와이파이가 연결되어 있지 않거나\n사전 서버에 연결할 수 없습니다.");
                        }
                    });
                } catch (Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            showMessage("⚠️", "검색 중 오류가 발생했습니다",
                                    "잠시 후 다시 시도해 주세요.");
                        }
                    });
                }
            }
        });
    }

    private void searchEncyclopedia(final String query) {
        showLoading("백과사전을 검색하는 중...");
        searchExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final EncyclopediaClient.EncyclopediaResult result = encyclopediaClient.lookup(query);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (currentMode != MODE_WIKI) return;
                            if (result.hasData()) {
                                addToHistory(result.title);
                                renderEncyclopediaResult(result);
                            } else {
                                showMessage("🔍", "백과사전 항목을 찾을 수 없습니다",
                                        "'" + query + "'에 대한 항목이 없습니다.\n다른 키워드로 검색해 보세요.");
                            }
                        }
                    });
                } catch (DictionaryClient.NetworkUnavailableException e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            showMessage("📶", "인터넷 연결을 확인해 주세요",
                                    "와이파이가 연결되어 있지 않거나\n백과사전 서버에 연결할 수 없습니다.");
                        }
                    });
                } catch (Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            showMessage("⚠️", "검색 중 오류가 발생했습니다",
                                    "잠시 후 다시 시도해 주세요.");
                        }
                    });
                }
            }
        });
    }

    private void showLoading(String text) {
        tvLoadingText.setText(text);
        layoutLoading.setVisibility(View.VISIBLE);
        layoutMessage.setVisibility(View.GONE);
        scrollResult.setVisibility(View.GONE);
    }

    private void showMessage(String icon, String title, String sub) {
        layoutLoading.setVisibility(View.GONE);
        scrollResult.setVisibility(View.GONE);
        layoutMessage.setVisibility(View.VISIBLE);
        tvMessageIcon.setText(icon);
        tvMessageTitle.setText(title);
        tvMessageSub.setText(sub);
    }

    // ==================== Render Dictionary Result ====================

    private void renderDictionaryResult(final DictionaryClient.WordResult res) {
        layoutLoading.setVisibility(View.GONE);
        layoutMessage.setVisibility(View.GONE);
        scrollResult.setVisibility(View.VISIBLE);
        scrollResult.scrollTo(0, 0);
        layoutResultContent.removeAllViews();

        // 1. Word Header Card
        LinearLayout headerCard = createCard();
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout wordCol = new LinearLayout(this);
        wordCol.setOrientation(LinearLayout.VERTICAL);
        wordCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvWord = new TextView(this);
        tvWord.setText(res.word);
        tvWord.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        tvWord.setTypeface(Typeface.DEFAULT_BOLD);
        tvWord.setTextColor(Color.parseColor(isDarkTheme ? "#F1F5F9" : "#111827"));
        wordCol.addView(tvWord);

        if (!res.phonetic.isEmpty()) {
            TextView tvPhonetic = new TextView(this);
            tvPhonetic.setText(res.phonetic);
            tvPhonetic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvPhonetic.setTextColor(Color.parseColor(isDarkTheme ? "#60A5FA" : "#2563EB"));
            tvPhonetic.setPadding(0, dp(2), 0, 0);
            wordCol.addView(tvPhonetic);
        }

        if (res.fromCache) {
            TextView tvCache = new TextView(this);
            tvCache.setText("오프라인 캐시 결과");
            tvCache.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvCache.setTextColor(Color.parseColor("#9CA3AF"));
            tvCache.setPadding(0, dp(4), 0, 0);
            wordCol.addView(tvCache);
        }

        headerRow.addView(wordCol);

        Button btnSpeak = new Button(this);
        btnSpeak.setText("🔊 발음");
        btnSpeak.setTextColor(Color.parseColor(isDarkTheme ? "#BFDBFE" : "#1E40AF"));
        btnSpeak.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnSpeak.setTypeface(Typeface.DEFAULT_BOLD);
        btnSpeak.setBackgroundResource(isDarkTheme ? R.drawable.bg_chip_dark : R.drawable.bg_chip);
        btnSpeak.setStateListAnimator(null);
        btnSpeak.setPadding(dp(14), dp(8), dp(14), dp(8));
        btnSpeak.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playPronunciation(res.audioUrl, res.word);
            }
        });
        headerRow.addView(btnSpeak);

        headerCard.addView(headerRow);
        layoutResultContent.addView(headerCard);

        // 2. Korean Meaning Card (영한사전)
        if (!res.koreanPrimary.isEmpty() || !res.koreanGroups.isEmpty()) {
            LinearLayout korCard = createCard();
            korCard.addView(createSectionHeader("영한 사전 (한국어 뜻)"));

            if (!res.koreanPrimary.isEmpty()) {
                TextView tvPrimary = new TextView(this);
                tvPrimary.setText(res.koreanPrimary);
                tvPrimary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                tvPrimary.setTypeface(Typeface.DEFAULT_BOLD);
                tvPrimary.setTextColor(Color.parseColor(isDarkTheme ? "#93C5FD" : "#1B365D"));
                tvPrimary.setPadding(0, dp(6), 0, dp(8));
                korCard.addView(tvPrimary);
            }

            for (DictionaryClient.KoreanGroup group : res.koreanGroups) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));

                row.addView(createPosBadge(DictionaryClient.translatePos(group.partOfSpeech)));

                StringBuilder joined = new StringBuilder();
                for (int i = 0; i < group.terms.size(); i++) {
                    if (i > 0) joined.append(",  ");
                    joined.append(group.terms.get(i));
                }

                TextView tvTerms = new TextView(this);
                tvTerms.setText(joined.toString());
                tvTerms.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                tvTerms.setTextColor(Color.parseColor(isDarkTheme ? "#E2E8F0" : "#1F2937"));
                tvTerms.setLineSpacing(dp(3), 1f);
                tvTerms.setPadding(0, dp(5), 0, 0);
                row.addView(tvTerms);

                korCard.addView(row);
            }

            layoutResultContent.addView(korCard);
        }

        // 3. English Dictionary Card (영영사전)
        if (!res.englishMeanings.isEmpty()) {
            LinearLayout engCard = createCard();
            engCard.addView(createSectionHeader("영영 사전 (English Definitions)"));

            for (int mIdx = 0; mIdx < res.englishMeanings.size(); mIdx++) {
                DictionaryClient.EnglishMeaning meaning = res.englishMeanings.get(mIdx);

                if (mIdx > 0) {
                    engCard.addView(createDivider());
                }

                String posLabel = DictionaryClient.translatePos(meaning.partOfSpeech);
                if (!meaning.partOfSpeech.isEmpty() && !posLabel.equals(meaning.partOfSpeech)) {
                    posLabel = posLabel + " (" + meaning.partOfSpeech + ")";
                }
                TextView posBadge = createPosBadge(posLabel);
                LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                badgeParams.setMargins(0, dp(6), 0, dp(6));
                posBadge.setLayoutParams(badgeParams);
                engCard.addView(posBadge);

                for (int dIdx = 0; dIdx < meaning.definitions.size(); dIdx++) {
                    DictionaryClient.EnglishDefinition def = meaning.definitions.get(dIdx);

                    TextView tvDef = new TextView(this);
                    tvDef.setText((dIdx + 1) + ". " + def.definition);
                    tvDef.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    tvDef.setTextColor(Color.parseColor(isDarkTheme ? "#F1F5F9" : "#111827"));
                    tvDef.setLineSpacing(dp(3), 1f);
                    tvDef.setPadding(0, dp(4), 0, dp(2));
                    engCard.addView(tvDef);

                    if (def.example != null && !def.example.isEmpty()) {
                        final String exampleText = def.example;
                        TextView tvEx = new TextView(this);
                        tvEx.setText("“" + exampleText + "”");
                        tvEx.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                        tvEx.setTypeface(Typeface.DEFAULT, Typeface.ITALIC);
                        tvEx.setTextColor(Color.parseColor(isDarkTheme ? "#94A3B8" : "#4B5563"));
                        tvEx.setLineSpacing(dp(2), 1f);
                        tvEx.setPadding(dp(14), dp(2), 0, dp(6));
                        tvEx.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                speakTts(exampleText);
                            }
                        });
                        engCard.addView(tvEx);
                    }
                }

                if (!meaning.synonyms.isEmpty()) {
                    TextView tvSynLabel = new TextView(this);
                    tvSynLabel.setText("유의어 (눌러서 검색)");
                    tvSynLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    tvSynLabel.setTextColor(Color.parseColor(isDarkTheme ? "#94A3B8" : "#6B7280"));
                    tvSynLabel.setPadding(0, dp(8), 0, dp(4));
                    engCard.addView(tvSynLabel);

                    HorizontalScrollView hsv = new HorizontalScrollView(this);
                    hsv.setHorizontalScrollBarEnabled(false);
                    LinearLayout synRow = new LinearLayout(this);
                    synRow.setOrientation(LinearLayout.HORIZONTAL);
                    for (final String syn : meaning.synonyms) {
                        TextView chip = createChip(syn);
                        chip.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                triggerSearch(syn);
                            }
                        });
                        synRow.addView(chip);
                    }
                    hsv.addView(synRow);
                    engCard.addView(hsv);
                }
            }

            layoutResultContent.addView(engCard);
        }
    }

    // ==================== Render Encyclopedia Result ====================

    private void renderEncyclopediaResult(EncyclopediaClient.EncyclopediaResult res) {
        layoutLoading.setVisibility(View.GONE);
        layoutMessage.setVisibility(View.GONE);
        scrollResult.setVisibility(View.VISIBLE);
        scrollResult.scrollTo(0, 0);
        layoutResultContent.removeAllViews();

        // 1. Title Card
        LinearLayout titleCard = createCard();

        TextView badge = createPosBadge("ko".equals(res.language) ? "한국어 위키백과" : "English Wikipedia");
        titleCard.addView(badge);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(res.title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(Color.parseColor(isDarkTheme ? "#F1F5F9" : "#111827"));
        tvTitle.setPadding(0, dp(8), 0, 0);
        titleCard.addView(tvTitle);

        if (res.fromCache) {
            TextView tvCache = new TextView(this);
            tvCache.setText("오프라인 캐시 결과");
            tvCache.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tvCache.setTextColor(Color.parseColor("#9CA3AF"));
            tvCache.setPadding(0, dp(4), 0, 0);
            titleCard.addView(tvCache);
        }

        layoutResultContent.addView(titleCard);

        // 2. Related Topics Card (if any)
        if (!res.relatedTitles.isEmpty()) {
            LinearLayout relCard = createCard();
            relCard.addView(createSectionHeader("관련 항목 (눌러서 보기)"));

            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setPadding(0, dp(6), 0, 0);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (final String relTitle : res.relatedTitles) {
                TextView chip = createChip(relTitle);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        triggerSearch(relTitle);
                    }
                });
                row.addView(chip);
            }
            hsv.addView(row);
            relCard.addView(hsv);
            layoutResultContent.addView(relCard);
        }

        // 3. Encyclopedia Article Body Card (parse == headings == cleanly)
        LinearLayout bodyCard = createCard();
        String[] lines = res.extract.split("\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("==") && line.endsWith("==")) {
                String heading = line.replaceAll("^=+\\s*", "").replaceAll("\\s*=+$", "").trim();
                if (heading.isEmpty()) continue;
                // Skip empty reference/external link sections
                if (heading.equals("같이 보기") || heading.equals("외부 링크")
                        || heading.equals("각주") || heading.equals("참고 문헌")
                        || heading.equalsIgnoreCase("See also")
                        || heading.equalsIgnoreCase("References")
                        || heading.equalsIgnoreCase("External links")) {
                    break;
                }
                TextView tvHeading = new TextView(this);
                tvHeading.setText(heading);
                tvHeading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                tvHeading.setTypeface(Typeface.DEFAULT_BOLD);
                tvHeading.setTextColor(Color.parseColor(isDarkTheme ? "#93C5FD" : "#1B365D"));
                tvHeading.setPadding(0, dp(14), 0, dp(4));
                bodyCard.addView(tvHeading);
            } else {
                TextView tvPara = new TextView(this);
                tvPara.setText(line);
                tvPara.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                tvPara.setTextColor(Color.parseColor(isDarkTheme ? "#E2E8F0" : "#1F2937"));
                tvPara.setLineSpacing(dp(5), 1f);
                tvPara.setPadding(0, dp(4), 0, dp(8));
                bodyCard.addView(tvPara);
            }
        }
        layoutResultContent.addView(bodyCard);
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(isDarkTheme ? R.drawable.bg_card_dark : R.drawable.bg_card);
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, dp(12));
        card.setLayoutParams(params);
        return card;
    }

    private View createDivider() {
        View divider = new View(this);
        LinearLayout.LayoutParams divParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        divParams.setMargins(0, dp(10), 0, dp(10));
        divider.setLayoutParams(divParams);
        divider.setBackgroundColor(Color.parseColor(isDarkTheme ? "#334155" : "#E5E7EB"));
        return divider;
    }

    private TextView createSectionHeader(String title) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor(isDarkTheme ? "#94A3B8" : "#6B7280"));
        tv.setPadding(0, 0, 0, dp(4));
        return tv;
    }

    private TextView createPosBadge(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor("#1D4ED8"));
        tv.setBackgroundResource(R.drawable.bg_pos_badge);
        tv.setPadding(dp(8), dp(3), dp(8), dp(3));
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    private TextView createChip(String text) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chip.setTextColor(Color.parseColor(isDarkTheme ? "#BFDBFE" : "#1E40AF"));
        chip.setBackgroundResource(isDarkTheme ? R.drawable.bg_chip_dark : R.drawable.bg_chip);
        chip.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, dp(6), 0);
        chip.setLayoutParams(params);
        return chip;
    }

    // ==================== Audio Pronunciation ====================

    private void playPronunciation(final String audioUrl, final String word) {
        if (audioUrl != null && !audioUrl.isEmpty()) {
            releaseMediaPlayer();
            try {
                mediaPlayer = new MediaPlayer();
                mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                mediaPlayer.setDataSource(audioUrl);
                mediaPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                    @Override
                    public void onPrepared(MediaPlayer mp) {
                        mp.start();
                    }
                });
                mediaPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                    @Override
                    public boolean onError(MediaPlayer mp, int what, int extra) {
                        speakTts(word);
                        return true;
                    }
                });
                mediaPlayer.prepareAsync();
                return;
            } catch (Exception ignored) {
            }
        }
        speakTts(word);
    }

    private void speakTts(String text) {
        if (ttsReady && tts != null) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word_tts");
        } else {
            Toast.makeText(this, "음성 재생을 사용할 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void releaseMediaPlayer() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
    }

    // ==================== Search History ====================

    private String currentHistoryKey() {
        return currentMode == MODE_DICT ? KEY_HISTORY_DICT : KEY_HISTORY_WIKI;
    }

    private List<String> getHistory() {
        SharedPreferences prefs = getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(currentHistoryKey(), "");
        List<String> list = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String item : raw.split("\\|")) {
                if (!item.trim().isEmpty()) {
                    list.add(item.trim());
                }
            }
        }
        return list;
    }

    private void addToHistory(String word) {
        List<String> list = getHistory();
        list.remove(word);
        list.add(0, word);
        while (list.size() > MAX_HISTORY) {
            list.remove(list.size() - 1);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("|");
            sb.append(list.get(i));
        }
        getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
                .edit().putString(currentHistoryKey(), sb.toString()).apply();
        renderRecentHistory();
    }

    private void clearHistory() {
        getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
                .edit().remove(currentHistoryKey()).apply();
        renderRecentHistory();
    }

    private void renderRecentHistory() {
        List<String> list = getHistory();
        layoutRecentChips.removeAllViews();
        if (list.isEmpty()) {
            layoutRecentContainer.setVisibility(View.GONE);
            return;
        }
        layoutRecentContainer.setVisibility(View.VISIBLE);
        for (final String word : list) {
            TextView chip = createChip(word);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    triggerSearch(word);
                }
            });
            layoutRecentChips.addView(chip);
        }
    }

    // ==================== Admin PIN & Kiosk Menu ====================

    private void showAdminPinDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("관리자 PIN 입력 (초기값: 1234)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
                .setTitle("관리자 인증")
                .setView(input)
                .setPositiveButton("확인", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String pin = input.getText().toString().trim();
                        if (kioskManager.verifyPin(pin)) {
                            showAdminMenuDialog();
                        } else {
                            Toast.makeText(MainActivity.this, "PIN 번호가 일치하지 않습니다.", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showAdminMenuDialog() {
        final boolean isOwner = kioskManager.isDeviceOwner();
        final boolean isLocked = kioskManager.isKioskEnabledPref();

        final List<String> items = new ArrayList<>();
        if (isOwner) {
            if (isLocked) {
                items.add("🔓 잠금 일시 해제 (관리자 모드)");
            } else {
                items.add("🔒 완전 잠금 다시 켜기");
            }
            items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
            items.add("📶 Wi-Fi 설정 열기");
            items.add("🔑 관리자 PIN 번호 변경");
            items.add("⚠️ Device Owner 해제 (앱 삭제 준비)");
        } else {
            items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
            items.add("📋 완전 잠금(Device Owner) ADB 명령어 보기");
            items.add("📌 화면 고정(Screen Pinning) 테스트");
            items.add("📶 Wi-Fi 설정 열기");
            items.add("🔑 관리자 PIN 번호 변경");
        }

        new AlertDialog.Builder(this)
                .setTitle(isOwner ? "관리자 메뉴 (Device Owner 활성)" : "관리자 메뉴 (일반 모드)")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String selected = items.get(which);
                        if (selected.startsWith("🔓")) {
                            kioskManager.disableKioskMode(MainActivity.this);
                            updateLockBadge();
                            Toast.makeText(MainActivity.this,
                                    "잠금이 일시 해제되었습니다. 홈 버튼과 설정을 사용할 수 있습니다.",
                                    Toast.LENGTH_LONG).show();
                        } else if (selected.startsWith("🔒")) {
                            kioskManager.enableKioskMode(MainActivity.this);
                            updateLockBadge();
                            Toast.makeText(MainActivity.this,
                                    "완전 잠금 모드가 활성화되었습니다.",
                                    Toast.LENGTH_SHORT).show();
                        } else if (selected.startsWith("⌨️")) {
                            openKeyboardSettings(isOwner);
                        } else if (selected.startsWith("📶")) {
                            if (isOwner) {
                                kioskManager.disableKioskMode(MainActivity.this);
                                updateLockBadge();
                            }
                            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
                        } else if (selected.startsWith("🔑")) {
                            showChangePinDialog();
                        } else if (selected.startsWith("📋")) {
                            showAdbHelpDialog();
                        } else if (selected.startsWith("📌")) {
                            try {
                                startLockTask();
                            } catch (Exception e) {
                                Toast.makeText(MainActivity.this,
                                        "설정 > 잠금화면 및 보안 > 기타 보안 설정 > 창 고정 기능을 켜주세요.",
                                        Toast.LENGTH_LONG).show();
                            }
                        } else if (selected.startsWith("⚠️")) {
                            confirmClearDeviceOwner();
                        }
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void openKeyboardSettings(boolean isOwner) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                String defaultIme = Settings.Secure.getString(
                        getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
                for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
                    if (imi.getId().equals(defaultIme) && imi.getSettingsActivity() != null) {
                        Intent intent = new Intent(Intent.ACTION_MAIN);
                        intent.setComponent(new ComponentName(imi.getPackageName(), imi.getSettingsActivity()));
                        startActivity(intent);
                        return;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // Fallback: open system input method settings (temporarily unlock if Device Owner)
        if (isOwner) {
            kioskManager.disableKioskMode(MainActivity.this);
            updateLockBadge();
        }
        startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
    }

    private void showChangePinDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("새 PIN 번호 (4자리 이상 숫자)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
                .setTitle("관리자 PIN 변경")
                .setView(input)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String newPin = input.getText().toString().trim();
                        if (newPin.length() < 4) {
                            Toast.makeText(MainActivity.this, "PIN은 4자리 이상 입력해 주세요.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        kioskManager.setPin(newPin);
                        Toast.makeText(MainActivity.this, "관리자 PIN이 변경되었습니다.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showAdbHelpDialog() {
        String msg = "완전 잠금(Device Owner)을 활성화하려면:\n\n"
                + "1. 폰 설정 > 계정에서 Google/Samsung 계정을 모두 제거 (또는 공장초기화 후 계정 로그인 건너뛰기)\n"
                + "2. 개발자 옵션에서 'USB 디버깅' 켜기\n"
                + "3. PC와 USB 연결 후 아래 명령어 1회 실행:\n\n"
                + kioskManager.getAdbCommand();

        new AlertDialog.Builder(this)
                .setTitle("Device Owner 설정 방법")
                .setMessage(msg)
                .setPositiveButton("확인", null)
                .show();
    }

    private void confirmClearDeviceOwner() {
        new AlertDialog.Builder(this)
                .setTitle("Device Owner 해제")
                .setMessage("완전 잠금 권한을 해제하시겠습니까?\n해제 후에는 일반 앱처럼 삭제할 수 있으며, 다시 잠그려면 PC에서 ADB 명령을 재실행해야 합니다.")
                .setPositiveButton("해제", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean ok = kioskManager.clearDeviceOwner(MainActivity.this);
                        updateLockBadge();
                        Toast.makeText(MainActivity.this,
                                ok ? "Device Owner가 해제되었습니다. 이제 앱을 삭제할 수 있습니다."
                                        : "해제에 실패했습니다.",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ==================== Utilities ====================

    private void hideKeyboard() {
        View view = getCurrentFocus();
        if (view != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        }
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
