package com.torrenta.ui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import com.torrenta.AppInfo;
import com.torrenta.automation.AutomationSettings;
import com.torrenta.content.UnsafeContent;
import com.torrenta.engine.Engine;
import com.torrenta.engine.EngineEvent;
import com.torrenta.engine.EngineProfile;
import com.torrenta.engine.EngineSettings;
import com.torrenta.engine.ShareLimit;
import com.torrenta.engine.WatchFolder;
import com.torrenta.engine.transmission.TransmissionEngine;
import com.torrenta.os.Autostart;
import com.torrenta.rss.Feed;
import com.torrenta.rss.RssService;
import com.torrenta.rss.Rule;
import com.torrenta.search.SearchException;
import com.torrenta.search.TorznabEndpoint;
import com.torrenta.search.TorznabProvider;
import com.torrenta.store.DefinitionStore;
import com.torrenta.store.LabelStore;
import com.torrenta.store.ProfileStore;
import com.torrenta.store.SearchProviderStore;
import com.torrenta.store.Settings;
import com.torrenta.store.WatchFolderStore;
import com.torrenta.webapi.Passwords;
import com.torrenta.webapi.WebApiConfig;
import com.torrenta.webapi.WebApiService;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The Settings window: a sidebar of pages, a search box that filters rows across all of them, and
 * controls that write through the moment they change. Carried over from Termina's.
 *
 * <p>There is no OK button. Every control applies live and {@link Settings#saveQuietly()} writes
 * the file; Close is just a way to dismiss the window. Reset forgets this window's keys.
 */
final class SettingsWindow {

    /** Sidebar groups; a page belongs to one. */
    enum Group {
        APPLICATION("application"),
        ENGINE("engine");

        private final String id;

        Group(String id) {
            this.id = id;
        }

        /** The sidebar heading in the UI language, read at call time: the language is chosen after enums load. */
        String title() {
            return tr("settings.group." + id);
        }
    }

    /** The pages. Connection, Speed, BitTorrent and Advanced join as their settings arrive. */
    enum Category {
        GENERAL(Group.APPLICATION, "general"),
        KEYBOARD(Group.APPLICATION, "keyboard"),
        ADDING(Group.APPLICATION, "adding"),
        WATCH(Group.APPLICATION, "watchFolders"),
        AUTOMATION(Group.APPLICATION, "automation"),
        SEARCH(Group.APPLICATION, "search"),
        RSS(Group.APPLICATION, "rss"),
        SYNC(Group.APPLICATION, "sync"),
        REMOTE(Group.APPLICATION, "remote"),
        LABELS(Group.APPLICATION, "labels"),
        ENGINE_PROFILES(Group.ENGINE, "engine"),
        CONNECTION(Group.ENGINE, "connection"),
        PROTOCOL(Group.ENGINE, "protocol"),
        IP_FILTER(Group.ENGINE, "ipFilter"),
        SPEED(Group.ENGINE, "speed"),
        QUEUE(Group.ENGINE, "queue");

        final Group group;
        /** The page's key segment: {@code settings.<id>.*} in the catalogue. */
        final String id;

        Category(Group group, String id) {
            this.group = group;
            this.id = id;
        }

        /** The page title in the UI language, read at call time: the language is chosen after enums load. */
        String title() {
            return tr("settings." + id + ".title");
        }
    }

    /** {@code capability} is what the row needs of the engine, or null for every engine. */
    private record Row(
            Category category, Node node, String keywords, VBox section, Engine.@Nullable Capability capability) {
        Row(Category category, Node node, String keywords, VBox section) {
            this(category, node, keywords, section, null);
        }
    }

    /** Rows and pages the engine in use cannot act on; hidden until another engine comes up. */
    private final Set<Node> engineHiddenRows = new java.util.HashSet<>();

    private final Set<Category> engineHiddenPages = new LinkedHashSet<>();
    private String engineQuery = "";

    /** The keys this window owns, for Reset. */
    private static final String[] OWNED_KEYS = concat(
            new String[] {
                Settings.UI_LANGUAGE,
                Settings.UI_KEYMAP,
                Settings.THEME,
                Settings.UPDATE_CHECK,
                Settings.ADD_START_PAUSED,
                Settings.ADD_SEQUENTIAL,
                Settings.ADD_CONTENT_LAYOUT,
                Settings.ADD_WITHOUT_ASKING,
                Settings.REMOVE_TO_TRASH,
                Settings.ADD_UNSAFE_CONTENT,
                Settings.ADD_DEDUP,
                Settings.ADD_PROBE_PRIVATE,
                Settings.UI_STATE_COLORS,
                Settings.UI_SIMPLE,
                Settings.UI_DENSITY,
                Settings.UI_ZOOM,
                Settings.UI_SIDEBAR,
                Settings.UI_SIDEBAR_SIDE,
                Settings.DETAIL_VISIBLE,
                Settings.DETAIL_SIDE,
                Settings.UI_EXTENDED_WINDOW,
                Settings.UI_PALETTE_KEY,
                Settings.UI_TRAY,
                Settings.UI_CLOSE_TO_TRAY,
                Settings.OS_HANDLER,
                Settings.OS_BADGE,
                Settings.OS_AUTOSTART_IN_TRAY
            },
            concat(
                    concat(Settings.DOWNLOAD_KEYS, concat(Settings.AUTOMATION_KEYS, Settings.RSS_KEYS)),
                    concat(
                            Settings.CONNECTION_KEYS,
                            concat(
                                    Settings.PROTOCOL_KEYS,
                                    concat(
                                            Settings.IPFILTER_KEYS,
                                            concat(Settings.SPEED_KEYS, Settings.QUEUE_KEYS))))));

    /** Told after an IP filter setting changed; {@code true} asks for a download now. */
    private java.util.function.Consumer<Boolean> onIpFilterChanged = force -> {};
    /** Told after an appearance setting the main window draws from changed. */
    private Runnable onAppearanceChanged = () -> {};
    /** Told after Simple mode's switch changed; the main window shows or hides what the mode leaves out. */
    private Runnable onSimpleChanged = () -> {};
    /** Told after the tray switch changed; the main window brings the icon up or takes it down. */
    private Runnable onTrayChanged = () -> {};
    /** Told after the handler switch changed; the main window (re)registers or unregisters. */
    private Runnable onHandlerChanged = () -> {};
    /** Told what a change of the start-at-login entry came to; the main window says it. */
    private java.util.function.Consumer<Autostart.Result> onAutostartChanged = result -> {};
    /** The start-at-login entry; a test hands in one on a folder of its own. */
    private Autostart autostartEntry = Autostart.here();
    /** Told after the badge switch changed; the main window brings the badge up or clears it. */
    private Runnable onBadgeChanged = () -> {};

    private java.util.function.Supplier<String> ipFilterStatus = () -> "";

    private static String[] concat(String[] a, String[] b) {
        String[] out = new String[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Told after any connection setting changed; the window applies them to the engine. */
    private Runnable onEngineSettingsChanged = () -> {};

    /** What the Categories and tags page tells the window, on the FX thread. */
    interface LabelsHost {
        /** A category was added or its save path changed, or a tag was added. */
        void labelsChanged();

        /** The category is gone; the torrents filed under it are to be unfiled. */
        void categoryDeleted(String name);

        /** The tag is gone; the torrents carrying it are to drop it. */
        void tagDeleted(String name);
    }

    private @Nullable LabelStore labelStore;
    private LabelsHost labelsHost = new LabelsHost() {
        @Override
        public void labelsChanged() {}

        @Override
        public void categoryDeleted(String name) {}

        @Override
        public void tagDeleted(String name) {}
    };
    private TableView<com.torrenta.engine.Category> categoryTable;
    private TextField categoryName;
    private TextField categoryPath;
    private Button categoryDelete;
    private ListView<String> tagList;
    private TextField newTag;
    private Button tagDelete;

    /** The store the Categories and tags page edits, and who to tell. */
    void setLabels(LabelStore store, LabelsHost host) {
        this.labelStore = store;
        this.labelsHost = host;
        reloadLabels();
    }

    /** What the Watch folders page tells the window, on the FX thread. */
    interface WatchHost {
        /** The list changed; the watcher is to be restarted on it. */
        void watchFoldersChanged();

        /** The watcher's state, for the page's status line. */
        String watchStatus();
    }

    private @Nullable WatchFolderStore watchStore;
    private WatchHost watchHost = new WatchHost() {
        @Override
        public void watchFoldersChanged() {}

        @Override
        public String watchStatus() {
            return "";
        }
    };
    private TableView<WatchFolder> watchTable;
    private Label watchStatusLabel;
    private @Nullable WatchFolderDialog watchDialog;

    private TextField onAdded;
    private TextField onFinished;
    private TextField onSeedingDone;
    private TextField onUpdated;
    private CheckBox notifyUpdated;
    private CheckBox notifyAdded;
    private CheckBox notifyFinished;
    private CheckBox notifySeedingDone;
    private CheckBox notifyError;
    /** The Automation page's Test button; the outcome lands in the event log. */
    private Runnable testNotification = () -> {};

    void setOnTestNotification(Runnable test) {
        this.testNotification = test;
    }

    /** The General page's "Show debug log" button; the window that owns the log's window answers. */
    private Runnable showDebugLog = () -> {};

    void setOnShowDebugLog(Runnable show) {
        this.showDebugLog = show;
    }

    /** The store the Watch folders page edits, and who to tell. */
    void setWatchFolders(WatchFolderStore store, WatchHost host) {
        this.watchStore = store;
        this.watchHost = host;
        reloadWatch();
    }

    /** FX thread: the page's status line, after the watcher moved. */
    void refreshWatchStatus() {
        if (watchStatusLabel != null) watchStatusLabel.setText(watchHost.watchStatus());
    }

    private @Nullable SearchProviderStore searchStore;
    private Runnable onSearchProvidersChanged = () -> {};
    private TableView<TorznabEndpoint> searchTable;
    private Label searchStatusLabel;
    private @Nullable SearchProviderDialog searchDialog;
    /** Asks a server for the page's Test; a capture swaps a fake in. */
    private SearchProviderDialog.Tester searchTester = endpoint -> new TorznabProvider(endpoint).capabilities();

    /** The store the Search page edits, and who to tell when the list changed (FX thread). */
    void setSearchProviders(SearchProviderStore store, Runnable onChanged) {
        this.searchStore = store;
        this.onSearchProvidersChanged = onChanged;
        reloadSearch();
    }

    private @Nullable RssService rssService;
    private TableView<Feed> rssTable;
    private Label rssStatusLabel;
    private @Nullable FeedDialog rssDialog;
    private Spinner<Integer> rssMinutes;
    private CheckBox rssAutoDownload;
    private TableView<Rule> rulesTable;
    private Label rulesStatusLabel;
    private @Nullable RuleDialog ruleDialog;

    /** The reader the RSS page edits; its changes come back through the service's listener (FX thread). */
    void setRss(RssService service) {
        this.rssService = service;
        service.addListener(id -> reloadRss());
        reloadRss();
    }

    /** The RSS page's status line, or the open feed dialog's, for a capture; empty when it says nothing. */
    String rssStatus() {
        if (rssDialog != null && rssDialog.isShowing()) return rssDialog.statusText();
        return rssStatusLabel == null ? "" : rssStatusLabel.getText();
    }

    /** Picks keymap {@code id} on the Keyboard page, as a hand would; the listener writes and applies. */
    void keymapForCapture(String id) {
        keymap.setValue(id);
    }

    /** Chooses the two layout rows as a person would, by id ({@code right/bottom}); the listeners write and apply. */
    void chooseLayoutForCapture(String sidebarId, String detailId) {
        for (SidebarPlace p : SidebarPlace.values()) if (p.id().equals(sidebarId)) sidebarPlace.setValue(p);
        for (DetailPlace p : DetailPlace.values()) if (p.id().equals(detailId)) detailPlace.setValue(p);
    }

    void hideForCapture() {
        stage.hide();
    }

    /** Opens the Add Feed dialog from the RSS page, on the next pulse, with the URL typed in. */
    void openRssDialogForCapture(String url) {
        selectPageForCapture("RSS");
        javafx.application.Platform.runLater(() -> addRssFeed(url));
    }

    /** Opens the Add RSS Rule dialog from the RSS page, on the next pulse, must-contain typed in. */
    void openRuleDialogForCapture(String mustContain) {
        selectPageForCapture("RSS");
        javafx.application.Platform.runLater(() -> addRule(mustContain.isEmpty() ? "" : mustContain, mustContain));
    }

    /** The Rules table's lines, for a capture: "name | on | feeds | last match". */
    List<String> rulesForCapture() {
        List<String> out = new ArrayList<>();
        if (rulesTable == null || rssService == null) return out;
        Map<String, String> names = rssService.namesById();
        for (Rule r : rulesTable.getItems()) {
            out.add(r.name() + " | " + (r.enabled() ? "on" : "off") + " | " + RuleText.feedsText(r, names) + " | "
                    + RuleText.lastMatchText(r, System.currentTimeMillis()));
        }
        return out;
    }

    /** The open rule dialog's Matches heading and lines, for a capture; empty while none is open. */
    String ruleMatchesForCapture() {
        return ruleDialog != null && ruleDialog.isShowing() ? ruleDialog.matchesForCapture() : "";
    }

    /** The open rule dialog's problem line, for a capture. */
    String ruleProblemForCapture() {
        return ruleDialog != null && ruleDialog.isShowing() ? ruleDialog.problemText() : "";
    }

    /**
     * "Create rule from title": the RSS page, then the Add RSS Rule dialog with the name and
     * must-contain filled from the title. FX thread, the window shown already.
     */
    void createRuleFromTitle(String title) {
        selectPageForCapture("RSS");
        String phrase = RuleText.mustContainFromTitle(title);
        javafx.application.Platform.runLater(() -> addRule(phrase, phrase));
    }

    private @Nullable DefinitionStore definitionStore;
    private Runnable openDefinitionFolder = () -> {};
    private TableView<DefinitionStore.Entry> definitionTable;
    private Label definitionStatusLabel;

    /**
     * The folder of definition files the Search page lists, and how to open it with the desktop;
     * changes (a reload, a switch) are told through the same hook as the Torznab list's.
     */
    void setSearchDefinitions(DefinitionStore store, Runnable openFolder) {
        this.definitionStore = store;
        this.openDefinitionFolder = openFolder;
        reloadDefinitions();
    }

    /** The definitions table's rows, "name | file | type | status | on", for a capture. */
    List<String> definitionsForCapture() {
        List<String> out = new ArrayList<>();
        if (definitionTable == null) return out;
        Set<String> off = settings.disabledSearchDefinitions();
        for (DefinitionStore.Entry e : definitionTable.getItems()) {
            out.add(e.name() + " | " + e.file().getFileName() + " | " + definitionType(e) + " | " + definitionStatus(e)
                    + " | " + (!e.loaded() ? "" : off.contains(e.id()) ? "off" : "on"));
        }
        return out;
    }

    /** Presses Reload definitions, for a capture. */
    void reloadDefinitionsForCapture() {
        selectPageForCapture("SEARCH");
        reloadDefinitionsPressed();
    }

    /** Shows the window on the Search page: the palette's "Search…" until the tab exists. */
    void showSearchProviders(Window owner) {
        show(owner);
        selectPageForCapture("SEARCH");
    }

    /** The Search page's status line, for a capture; empty when it says nothing. */
    String searchStatus() {
        if (searchDialog != null && searchDialog.isShowing()) return searchDialog.statusText();
        return searchStatusLabel == null ? "" : searchStatusLabel.getText();
    }

    /** The open watch-folder or search-provider dialog's scene, for a capture; null while none is open. */
    @Nullable
    Scene dialogScene() {
        if (watchDialog != null && watchDialog.isShowing()) return watchDialog.scene();
        if (searchDialog != null && searchDialog.isShowing()) return searchDialog.scene();
        if (rssDialog != null && rssDialog.isShowing()) return rssDialog.scene();
        if (ruleDialog != null && ruleDialog.isShowing()) return ruleDialog.scene();
        if (profileDialog != null && profileDialog.isShowing()) return profileDialog.scene();
        return null;
    }

    /** The open dialog's title, for a capture; empty while none is open. */
    String dialogTitle() {
        if (watchDialog != null && watchDialog.isShowing()) return watchDialog.title();
        if (searchDialog != null && searchDialog.isShowing()) return searchDialog.title();
        if (rssDialog != null && rssDialog.isShowing()) return rssDialog.title();
        if (ruleDialog != null && ruleDialog.isShowing()) return ruleDialog.title();
        if (profileDialog != null && profileDialog.isShowing()) return profileDialog.title();
        return "";
    }

    /** Dismisses an open dialog, so the capture hook can exit outside its nested event loop. */
    void closeDialogsForCapture() {
        if (watchDialog != null && watchDialog.isShowing()) watchDialog.cancel();
        if (searchDialog != null && searchDialog.isShowing()) searchDialog.cancel();
        if (rssDialog != null && rssDialog.isShowing()) rssDialog.cancel();
        if (ruleDialog != null && ruleDialog.isShowing()) ruleDialog.cancel();
        if (profileDialog != null && profileDialog.isShowing()) profileDialog.cancel();
    }

    /**
     * Opens the Add Search Provider dialog, on the next pulse (a nested event loop cannot start
     * from inside the capture hook's animation), with the URL filled in when one is given, and
     * presses Test when {@code test} is set.
     */
    void openSearchDialogForCapture(String url, boolean test) {
        selectPageForCapture("SEARCH");
        javafx.application.Platform.runLater(() -> {
            if (searchStore == null) return;
            searchDialog = new SearchProviderDialog(stage, null, searchTester)
                    .keptForSessionOnly(settings.secretsForSessionOnly());
            searchDialog.prefillUrl(url);
            if (test) javafx.application.Platform.runLater(searchDialog::runTest);
            Optional<TorznabEndpoint> made = searchDialog.showAndWait();
            searchDialog = null;
            made.ifPresent(this::addSearchProvider);
        });
    }

    /** Selects the first provider and presses the page's Test, for a capture. */
    void testSearchProviderForCapture() {
        selectPageForCapture("SEARCH");
        if (searchTable == null || searchTable.getItems().isEmpty()) return;
        searchTable.getSelectionModel().selectFirst();
        testSearchProvider();
    }

    /**
     * Opens the Add Watch Folder dialog, on the next pulse: a nested event loop cannot start from
     * inside the capture hook's animation.
     */
    void openWatchDialogForCapture() {
        selectPageForCapture("WATCH");
        javafx.application.Platform.runLater(this::addWatchFolder);
    }

    private final Settings settings;
    private final Stage stage = new Stage();
    /** An RSS change heard while hidden; the tables are filled when the window shows. */
    private boolean rssReloadOwed;

    private final Map<Category, Region> pages = new EnumMap<>(Category.class);
    private final List<Row> rows = new ArrayList<>();
    private final ListView<Object> sidebar = new ListView<>();
    private final StackPane pageHost = new StackPane();
    private final TextField search = new TextField();
    private final Set<Category> hiddenCategories = new LinkedHashSet<>();

    /** Guards control listeners while a page is being populated from stored values. */
    private boolean loading;

    private ChoiceBox<String> language;
    /** Theme ids, {@link Theme#SYSTEM} first. */
    private ChoiceBox<String> theme;

    private TextField downloadDir;
    private CheckBox incompleteEnabled;
    private TextField incompleteDir;
    private CheckBox partSuffix;
    private CheckBox preallocate;
    private CheckBox updateCheck;
    private CheckBox stateColors;
    private CheckBox simple;
    private ChoiceBox<Density> density;
    /** The interface zoom, in percent (WIN-12). */
    private ChoiceBox<Integer> zoom;

    private ChoiceBox<SidebarPlace> sidebarPlace;
    private ChoiceBox<DetailPlace> detailPlace;
    private CheckBox extendedWindow;
    private CheckBox tray;
    private CheckBox closeToTray;
    private CheckBox osHandler;
    private CheckBox osBadge;
    private CheckBox autostart;
    private CheckBox autostartInTray;
    private CheckBox removeToTrash;
    private CheckBox addStartPaused;
    private CheckBox addSequential;
    private ChoiceBox<com.torrenta.engine.FileRenames.Layout> addLayout;
    private CheckBox addWithoutAsking;
    private CheckBox addProbePrivate;
    private ChoiceBox<UnsafeContent> addUnsafeContent;
    private ChoiceBox<com.torrenta.engine.DedupMode> addDedup;
    private TextField directCurl;
    private TextField streamPlayer;
    private Spinner<Integer> followHours;
    private CheckBox followRemoveOld;
    private Spinner<Integer> directActive;
    private Spinner<Integer> port;
    private CheckBox randomPort;
    private TextField listenInterface;
    private CheckBox exitCheck;
    private TextField exitCheckUrl;
    private CheckBox pauseWhenExposed;
    private CheckBox ipv6;
    private CheckBox upnp;
    private Spinner<Integer> maxConnections;
    private Spinner<Integer> maxPerTorrent;
    private Spinner<Integer> uploadSlots;
    private ChoiceBox<EngineSettings.ProxyType> proxyType;
    private TextField proxyHost;
    private Spinner<Integer> proxyPort;
    private TextField proxyUsername;
    private PasswordField proxyPassword;
    private CheckBox proxyPeers;
    private CheckBox dht;
    private CheckBox pex;
    private CheckBox lsd;
    private CheckBox utp;
    private ChoiceBox<EngineSettings.Protocol.Encryption> encryption;
    private CheckBox anonymous;
    private TextArea defaultTrackers;

    void setOnEngineSettingsChanged(Runnable handler) {
        onEngineSettingsChanged = handler;
    }

    private @Nullable SettingsSync sync;
    private CheckBox syncEnabled;
    private TextField syncUrl;
    private TextField syncBranch;
    private Spinner<Integer> syncInterval;
    private Label syncStatus;
    private Button syncCreate;
    /** A Create on GitHub in flight: the button waits for it. */
    private final javafx.beans.property.BooleanProperty syncCreating =
            new javafx.beans.property.SimpleBooleanProperty();

    private Button syncNow;
    private Button syncDisconnect;

    /** The service the Sync page drives and reports on. */
    void setSync(SettingsSync sync) {
        this.sync = sync;
        sync.addListener(this::refreshSyncStatus);
        refreshSyncStatus();
    }

    /** FX thread: the live settings were replaced by a sync; show them. */
    void reloadFromSettings() {
        reload();
    }

    @Initializer // build() makes every page
    private void buildSync(VBox page) {
        VBox repository = section(page, tr("settings.sync.repository"));
        syncEnabled = new SettingSwitch();
        syncEnabled.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            if (now) connectSync();
            else {
                settings.setSyncEnabled(false);
                savedHere();
                if (sync != null) sync.settingsChanged();
            }
        });
        row(
                Category.SYNC,
                repository,
                tr("settings.sync.enabled"),
                tr("settings.sync.enabled.desc"),
                syncEnabled,
                tr("settings.sync.enabled.keywords"));
        syncUrl = new TextField();
        syncUrl.setPrefColumnCount(18);
        syncUrl.setPromptText("https://github.com/you/torrenta-settings.git");
        // The URL is written, then connected to, on Enter or on leaving the field (SET-04).
        syncUrl.setOnAction(e -> commitSyncUrl());
        syncUrl.focusedProperty().addListener((o, was, now) -> {
            if (!now) commitSyncUrl();
        });
        // Installed after the Enter handler above, which it runs after writing the URL.
        TextCommit.onEnterOrBlur(syncUrl, () -> loading, now -> {
            settings.setSyncUrl(now);
            savedHere();
            if (sync != null) sync.settingsChanged();
        });
        // Everything on the page waits for the switch; Create also for an empty URL.
        javafx.beans.binding.BooleanBinding off = syncEnabled.selectedProperty().not();
        syncUrl.disableProperty().bind(off);
        Button create = new Button(tr("settings.sync.createOnGitHub"));
        create.setOnAction(e -> createSyncRepository());
        create.disableProperty()
                .bind(javafx.beans.binding.Bindings.createBooleanBinding(
                        () -> !SyncPage.canCreate(syncEnabled.isSelected(), syncUrl.getText(), syncCreating.get()),
                        syncEnabled.selectedProperty(),
                        syncUrl.textProperty(),
                        syncCreating));
        syncCreate = create;
        row(
                Category.SYNC,
                repository,
                tr("settings.sync.url"),
                tr("settings.sync.url.desc"),
                new HBox(6, syncUrl, create),
                tr("settings.sync.url.keywords"));
        syncBranch = new TextField();
        syncBranch.setPrefColumnCount(10);
        syncBranch.setPromptText("main");
        syncBranch.disableProperty().bind(off);
        TextCommit.onEnterOrBlur(syncBranch, () -> loading, now -> {
            if (loading) return;
            settings.setSyncBranch(now);
            savedHere();
        });
        row(
                Category.SYNC,
                repository,
                tr("settings.sync.branch"),
                tr("settings.sync.branch.desc"),
                syncBranch,
                tr("settings.sync.branch.keywords"));
        syncInterval = new Spinner<>(1, 1440, 15, 5);
        syncInterval.setEditable(true);
        Spinners.commitOnBlur(syncInterval);
        syncInterval.setPrefWidth(90);
        syncInterval.disableProperty().bind(off);
        syncInterval.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setSyncIntervalMinutes(now);
            savedHere();
            if (sync != null) sync.settingsChanged();
        });
        row(
                Category.SYNC,
                repository,
                tr("settings.sync.interval"),
                tr("settings.sync.interval.desc"),
                syncInterval,
                tr("settings.sync.interval.keywords"));

        VBox status = section(page, tr("settings.sync.status"));
        syncStatus = new Label(tr("settings.sync.notConnected"));
        syncStatus.setWrapText(true);
        syncStatus.getStyleClass().add("settings-row-description");
        syncNow = new Button(tr("settings.sync.syncNow"));
        syncNow.setOnAction(e -> {
            if (sync != null) sync.syncNow();
        });
        syncDisconnect = new Button(tr("settings.sync.disconnect"));
        syncDisconnect.setOnAction(e -> disconnectSync());
        HBox syncButtons = new HBox(8, syncNow, syncDisconnect);
        syncButtons.disableProperty().bind(off);
        VBox statusBox = new VBox(8, syncStatus, syncButtons);
        status.getChildren().add(statusBox);
        rows.add(new Row(Category.SYNC, statusBox, tr("settings.sync.status.keywords"), status));
    }

    /** Enter in the URL field, or leaving it: connect, when the switch is on and nothing is connected yet. */
    private void commitSyncUrl() {
        // sync.enabled is set from the start of a connect, so one in flight is not started again.
        if (loading || !syncEnabled.isSelected() || settings.syncEnabled()) return;
        // Leaving an empty field is not a request; the switch already said what to do.
        if (SyncPage.connect(syncUrl.getText()) == SyncPage.Connect.NEED_URL) return;
        connectSync();
    }

    /**
     * Connects to the URL in the field: refuses one with a secret, shows what connecting brings, then
     * syncs. The switch stays on whatever happens, so the URL can be put right; {@code sync.enabled}
     * is set only while connecting and kept only once that worked.
     */
    private void connectSync() {
        String url = syncUrl.getText().trim();
        switch (SyncPage.connect(url)) {
            case NEED_URL -> {
                syncStatus.setText(tr("settings.sync.enterUrl"));
                // On the next pulse: the field is enabled by the same switch that called this.
                javafx.application.Platform.runLater(syncUrl::requestFocus);
                return;
            }
            case HAS_SECRET -> {
                syncStatus.setText(tr("settings.sync.urlHasSecret"));
                return;
            }
            case CONNECT -> {}
        }
        settings.setSyncUrl(url);
        settings.setSyncEnabled(true);
        savedHere();
        if (sync == null) return;
        syncStatus.setText(tr("settings.sync.looking"));
        sync.preview(url, settings.syncBranch(), report -> {
            if (!report.ok()) {
                settings.setSyncEnabled(false);
                savedHere();
                syncStatus.setText(report.summary());
                return;
            }
            if (!report.received().isEmpty()) {
                Alert ask = new Alert(
                        Alert.AlertType.CONFIRMATION,
                        tr(
                                "settings.sync.connectQuestion",
                                report.received().size(),
                                report.conflicts().size()));
                ask.setTitle(tr("settings.sync.connectHeader"));
                ask.setHeaderText(tr("settings.sync.connectHeader"));
                ask.initOwner(stage);
                DialogPanes.styled(ask.getDialogPane());
                StockButtons.translate(ask);
                if (!StockButtons.confirmed(ask.showAndWait())) {
                    settings.setSyncEnabled(false);
                    savedHere();
                    syncStatus.setText(tr("settings.sync.notConnected"));
                    return;
                }
            }
            SettingsSync s = sync;
            if (s == null) return;
            s.settingsChanged();
            s.syncNow();
        });
    }

    private void createSyncRepository() {
        createSyncRepository(null);
    }

    /** The Create on GitHub prompt; with a {@code typed} name, that name is entered and OK pressed, for a capture. */
    private void createSyncRepository(@Nullable String typed) {
        TextInputDialog ask = new TextInputDialog("torrenta-settings");
        ask.initOwner(stage);
        ask.setTitle(tr("settings.sync.create.title"));
        ask.setHeaderText(tr("settings.sync.create.header"));
        ask.setContentText(tr("settings.sync.create.name"));
        StockButtons.translate(ask);
        DialogPanes.styled(ask.getDialogPane());
        if (typed != null)
            javafx.application.Platform.runLater(() -> {
                ask.getEditor().setText(typed);
                StockButtons.okButton(ask).fire();
            });
        ask.showAndWait().map(String::trim).filter(n -> !n.isEmpty()).ifPresent(name -> {
            SettingsSync s = sync;
            if (s == null) return;
            syncCreating.set(true);
            syncStatus.setText(tr("settings.sync.creating", name));
            s.createOnGitHub(name, created -> {
                syncCreating.set(false);
                if (created.ok()) {
                    // Made to be used: connect at once rather than ask for the switch again.
                    syncUrl.setText(created.url());
                    connectSync();
                } else {
                    syncStatus.setText(tr("settings.sync.ghError", created.error()));
                }
            });
        });
    }

    private void disconnectSync() {
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, tr("settings.sync.disconnectQuestion"));
        ask.setTitle(tr("settings.sync.disconnect"));
        ask.setHeaderText(tr("settings.sync.disconnect"));
        ask.initOwner(stage);
        DialogPanes.styled(ask.getDialogPane());
        ButtonType yes = RemoveConfirm.destructive(ask, tr("settings.sync.disconnect"));
        if (ask.showAndWait().orElse(null) != yes) return;
        if (sync != null) sync.disconnect();
        reload();
    }

    private java.util.function.Supplier<WebApiService.Status> remoteStatusNow = WebApiService.Status::off;
    private java.util.function.Consumer<java.util.function.Consumer<WebApiService.Status>> remoteApply = then -> {};
    private CheckBox remoteEnabled;
    private TextField remoteAddress;
    private Spinner<Integer> remotePort;
    private TextField remoteDomains;
    private TextArea remoteRoots;
    private TextField remoteRootFolder;
    private TextField remoteUsername;
    private PasswordField remotePassword;
    private Label remotePasswordState;
    private TextField remoteHttpsFile;
    private PasswordField remoteHttpsPassword;
    private Label remoteStatus;
    private Label remoteWarning;
    private Button remoteUseFree;
    /** Typing an address or a port applies once the typing pauses, not at every key. */
    private final javafx.animation.PauseTransition remotePause =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(600));

    /**
     * The server the Remote access page drives: its status now, and a way to bring it in line with
     * the settings just saved that answers on the FX thread.
     */
    void setRemoteAccess(
            java.util.function.Supplier<WebApiService.Status> status,
            java.util.function.Consumer<java.util.function.Consumer<WebApiService.Status>> apply) {
        this.remoteStatusNow = status;
        this.remoteApply = apply;
        remotePause.setOnFinished(e -> applyRemote());
        showRemoteStatus(status.get());
    }

    @Initializer // build() makes every page
    private void buildRemote(VBox page) {
        VBox server = section(page, tr("settings.remote.server"));
        remoteEnabled = new SettingSwitch();
        remoteEnabled.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setWebApiEnabled(now);
            savedHere();
            applyRemote();
        });
        row(
                Category.REMOTE,
                server,
                tr("settings.remote.enabled"),
                tr("settings.remote.enabled.desc"),
                remoteEnabled,
                tr("settings.remote.enabled.keywords"));
        remoteAddress = new TextField();
        remoteAddress.setPrefColumnCount(12);
        remoteAddress.setPromptText(WebApiConfig.DEFAULT_ADDRESS);
        TextCommit.onEnterOrBlur(remoteAddress, () -> loading, now -> {
            if (loading) return;
            settings.setWebApiAddress(now);
            savedHere();
            remotePause.playFromStart();
        });
        row(
                Category.REMOTE,
                server,
                tr("settings.remote.address"),
                tr("settings.remote.address.desc"),
                remoteAddress,
                tr("settings.remote.address.keywords"));
        remotePort = new Spinner<>(1, 65535, WebApiConfig.DEFAULT_PORT, 1);
        remotePort.setEditable(true);
        Spinners.commitOnBlur(remotePort);
        remotePort.setPrefWidth(100);
        remotePort.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setWebApiPort(now);
            savedHere();
            remotePause.playFromStart();
        });
        row(
                Category.REMOTE,
                server,
                tr("settings.remote.port"),
                tr("settings.remote.port.desc"),
                remotePort,
                tr("settings.remote.port.keywords"));
        remoteDomains = new TextField();
        remoteDomains.setPrefColumnCount(14);
        // A * would switch the Host check off: the file may hold one, this row never writes it (SET-16).
        TextCommit.onEnterOrBlur(remoteDomains, () -> loading, SecurityOptions::domainsAllowed, now -> {
            if (loading) return;
            settings.setWebApiDomains(now);
            savedHere();
            remotePause.playFromStart();
        });
        row(
                Category.REMOTE,
                server,
                tr("settings.remote.domains"),
                tr("settings.remote.domains.desc"),
                remoteDomains,
                tr("settings.remote.domains.keywords"));
        remoteRoots = new TextArea();
        remoteRoots.setPrefRowCount(3);
        remoteRoots.setPrefColumnCount(20);
        TextCommit.onEnterOrBlur(remoteRoots, () -> loading, now -> {
            if (loading) return;
            // Read at each add: nothing to restart.
            settings.setWebApiRoots(now);
            savedHere();
        });
        row(
                Category.REMOTE,
                server,
                tr("settings.remote.roots"),
                tr("settings.remote.roots.desc"),
                remoteRoots,
                tr("settings.remote.roots.keywords"));
        remoteRootFolder = new TextField();
        remoteRootFolder.setPrefColumnCount(16);
        TextCommit.onEnterOrBlur(remoteRootFolder, () -> loading, now -> {
            if (loading) return;
            // Read at each request: nothing to restart.
            settings.setWebApiRootFolder(now);
            savedHere();
        });
        Button browseRoot = new Button(tr("common.browse"));
        browseRoot.setOnAction(e -> {
            javafx.stage.DirectoryChooser chooser = new javafx.stage.DirectoryChooser();
            chooser.setTitle(tr("settings.remote.rootFolder.chooser"));
            java.io.File chosen = chooser.showDialog(stage);
            if (chosen != null) remoteRootFolder.setText(chosen.getAbsolutePath());
        });
        row(
                Category.REMOTE,
                server,
                tr("settings.remote.rootFolder"),
                tr("settings.remote.rootFolder.desc"),
                new HBox(6, remoteRootFolder, browseRoot),
                tr("settings.remote.rootFolder.keywords"));

        VBox signIn = section(page, tr("settings.remote.signIn"));
        remoteUsername = new TextField();
        remoteUsername.setPrefColumnCount(12);
        TextCommit.onEnterOrBlur(remoteUsername, () -> loading, now -> {
            if (loading) return;
            settings.setWebApiUsername(now);
            savedHere();
            remotePause.playFromStart();
        });
        row(
                Category.REMOTE,
                signIn,
                tr("settings.remote.username"),
                tr("settings.remote.username.desc"),
                remoteUsername,
                tr("settings.remote.username.keywords"));
        remotePassword = new PasswordField();
        remotePassword.setPrefColumnCount(12);
        remotePassword.setPromptText(tr("settings.remote.password.prompt"));
        Button setPassword = new Button(tr("settings.remote.password.set"));
        setPassword.disableProperty().bind(remotePassword.textProperty().isEmpty());
        setPassword.setOnAction(e -> setRemotePassword());
        remotePassword.setOnAction(e -> {
            if (!remotePassword.getText().isEmpty()) setRemotePassword();
        });
        remotePasswordState = new Label();
        remotePasswordState.getStyleClass().add("settings-row-description");
        VBox passwordBox = new VBox(4, new HBox(6, remotePassword, setPassword), remotePasswordState);
        row(
                Category.REMOTE,
                signIn,
                tr("settings.remote.password"),
                tr("settings.remote.password.desc"),
                passwordBox,
                tr("settings.remote.password.keywords"));

        VBox https = section(page, tr("settings.remote.https"));
        remoteHttpsFile = new TextField();
        remoteHttpsFile.setPrefColumnCount(14);
        remoteHttpsFile.setPromptText(tr("settings.remote.httpsFile.prompt"));
        TextCommit.onEnterOrBlur(remoteHttpsFile, () -> loading, now -> {
            if (loading) return;
            settings.setWebApiHttps(now, remoteHttpsPassword.getText());
            savedHere();
            remotePause.playFromStart();
        });
        Button browse = new Button(tr("common.browse"));
        browse.setOnAction(e -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle(tr("settings.remote.httpsFile.chooser"));
            chooser.getExtensionFilters()
                    .add(new javafx.stage.FileChooser.ExtensionFilter(
                            tr("settings.remote.httpsFile.filter"), "*.p12", "*.pfx"));
            java.io.File chosen = chooser.showOpenDialog(stage);
            if (chosen != null) remoteHttpsFile.setText(chosen.getAbsolutePath());
        });
        row(
                Category.REMOTE,
                https,
                tr("settings.remote.httpsFile"),
                tr("settings.remote.httpsFile.desc"),
                new HBox(6, remoteHttpsFile, browse),
                tr("settings.remote.httpsFile.keywords"));
        remoteHttpsPassword = new PasswordField();
        remoteHttpsPassword.setPrefColumnCount(12);
        TextCommit.onEnterOrBlur(remoteHttpsPassword, () -> loading, now -> {
            if (loading) return;
            settings.setWebApiHttps(remoteHttpsFile.getText(), now);
            savedHere();
            remotePause.playFromStart();
        });
        row(
                Category.REMOTE,
                https,
                tr("settings.remote.httpsPassword"),
                tr("settings.remote.httpsPassword.desc"),
                remoteHttpsPassword,
                tr("settings.remote.httpsPassword.keywords"));

        VBox status = section(page, tr("settings.remote.status"));
        remoteStatus = new Label(tr("webapi.status.off"));
        remoteStatus.setWrapText(true);
        remoteStatus.getStyleClass().add("settings-row-description");
        remoteWarning = new Label(tr("settings.remote.exposed"));
        remoteWarning.setWrapText(true);
        remoteWarning.getStyleClass().addAll("settings-row-description", "settings-warning");
        remoteUseFree = new Button();
        remoteUseFree.setOnAction(e -> {
            Object port = remoteUseFree.getUserData();
            if (port instanceof Integer p) remotePort.getValueFactory().setValue(p);
        });
        VBox statusBox = new VBox(8, remoteStatus, remoteWarning, remoteUseFree);
        status.getChildren().add(statusBox);
        rows.add(new Row(Category.REMOTE, statusBox, tr("settings.remote.status.keywords"), status));
        showRemoteStatus(remoteStatusNow.get());
    }

    /** The password typed is hashed off the FX thread (PBKDF2 is slow on purpose), then kept as the hash. */
    private void setRemotePassword() {
        char[] typed = remotePassword.getText().toCharArray();
        remotePassword.clear();
        remotePasswordState.setText(tr("settings.remote.password.hashing"));
        Thread.ofVirtual().name("webapi-hash").start(() -> {
            String hash = Passwords.hash(typed, new java.security.SecureRandom());
            java.util.Arrays.fill(typed, '\0');
            javafx.application.Platform.runLater(() -> {
                settings.setWebApiPasswordHash(hash);
                savedHere();
                refreshRemotePasswordState();
                applyRemote();
            });
        });
    }

    private void refreshRemotePasswordState() {
        if (remotePasswordState == null) return;
        remotePasswordState.setText(
                Passwords.isSet(settings.webApi().passwordHash())
                        ? tr("settings.remote.password.isSet")
                        : tr("settings.remote.password.notSet"));
    }

    private void applyRemote() {
        remotePause.stop();
        remoteApply.accept(this::showRemoteStatus);
    }

    /** FX thread: the Status section, and the warning for an address others reach over plain HTTP. */
    void showRemoteStatus(WebApiService.Status status) {
        if (remoteStatus == null) return;
        remoteStatus.setText(status.text());
        WebApiConfig config = settings.webApi();
        boolean exposed = config.enabled() && config.exposed();
        remoteWarning.setVisible(exposed);
        remoteWarning.setManaged(exposed);
        boolean offer = status.freePort() > 0;
        remoteUseFree.setUserData(offer ? status.freePort() : null);
        remoteUseFree.setText(offer ? tr("settings.remote.useFree", String.valueOf(status.freePort())) : "");
        remoteUseFree.setVisible(offer);
        remoteUseFree.setManaged(offer);
    }

    /** FX thread: the Status section, from the service's state. */
    private void refreshSyncStatus() {
        if (syncStatus == null || sync == null) return;
        SettingsSync.State s = sync.state();
        String text =
                switch (s.phase()) {
                    case OFF -> tr("settings.sync.notConnected");
                    case SYNCING -> tr("settings.sync.syncing");
                    case IDLE ->
                        s.report() == null
                                ? tr("settings.sync.firstDue")
                                : tr(
                                        "settings.sync.lastSync",
                                        at(s.at()),
                                        s.report().summary());
                    case PROBLEM -> {
                        String summary = s.report() == null ? "" : s.report().summary();
                        yield s.at() == null
                                ? tr("settings.sync.problem", summary)
                                : tr("settings.sync.problemAt", summary, at(s.at()));
                    }
                };
        if (!s.account().isEmpty()) text += "\n" + tr("settings.sync.signingIn", s.account());
        syncStatus.setText(text);
        boolean on = s.phase() != SettingsSync.Phase.OFF;
        syncNow.setDisable(!on || s.phase() == SettingsSync.Phase.SYNCING);
        syncDisconnect.setDisable(!on && settings.syncUrl().isEmpty());
    }

    private static String at(java.time.@Nullable LocalDateTime when) {
        return when == null ? "" : when.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
    }

    void setOnAppearanceChanged(Runnable handler) {
        onAppearanceChanged = handler;
    }

    void setOnSimpleChanged(Runnable handler) {
        onSimpleChanged = handler;
    }

    void setOnTrayChanged(Runnable handler) {
        onTrayChanged = handler;
    }

    void setOnHandlerChanged(Runnable handler) {
        onHandlerChanged = handler;
    }

    void setOnBadgeChanged(Runnable handler) {
        onBadgeChanged = handler;
    }

    void setOnAutostartChanged(java.util.function.Consumer<Autostart.Result> handler) {
        onAutostartChanged = handler;
    }

    /** For a test: the entry on a home folder of its own, re-read at once. */
    void setAutostart(Autostart entry) {
        autostartEntry = entry;
        readAutostart();
    }

    /** The capture's click: {@code on}/{@code off} on the start-at-login box, {@code tray}/{@code window} on the next. */
    void autostartForCapture(String what) {
        switch (what) {
            case "on", "off" -> autostart.setSelected(what.equals("on"));
            case "tray", "window" -> autostartInTray.setSelected(what.equals("tray"));
            default -> throw new IllegalArgumentException("settings-autostart:" + what);
        }
    }

    /** The start-at-login box as it shows: ticked, enabled; for the capture hook. */
    String autostartDescription() {
        return "box=" + autostart.isSelected() + " enabled=" + !autostart.isDisable() + " inTray="
                + autostartInTray.isSelected();
    }

    void setOnIpFilterChanged(
            java.util.function.Consumer<Boolean> handler, java.util.function.Supplier<String> status) {
        onIpFilterChanged = handler;
        ipFilterStatus = status;
    }

    /** FX thread: the page's status line, after an apply. */
    void refreshIpFilterStatus() {
        if (ipFilterStatusLabel != null) ipFilterStatusLabel.setText(ipFilterStatus.get());
    }

    private CheckBox ipFilterEnabled;
    private TextField ipFilterUrl;
    private Spinner<Integer> ipFilterHours;
    private TextField ipFilterFile;
    private TextArea ipFilterBans;
    private Label ipFilterStatusLabel;
    private Spinner<Integer> speedDown;
    private Spinner<Integer> speedUp;
    private Spinner<Integer> altDown;
    private Spinner<Integer> altUp;
    private CheckBox altOn;
    private ChoiceBox<com.torrenta.session.SpeedMode.Rule> onBattery;
    private ChoiceBox<com.torrenta.session.SpeedMode.Rule> onMetered;
    private CheckBox scheduleOn;
    private TextField scheduleFrom;
    private TextField scheduleTo;
    private final java.util.Map<java.time.DayOfWeek, CheckBox> scheduleDays =
            new java.util.EnumMap<>(java.time.DayOfWeek.class);
    private CheckBox countOverhead;
    private Spinner<Integer> activeDownloads;
    private Spinner<Integer> activeSeeds;
    private Spinner<Integer> activeLimit;
    private Spinner<Integer> activeChecking;
    private CheckBox ignoreSlow;
    private Spinner<Double> shareRatio;
    private Spinner<Integer> shareMinutes;
    private ChoiceBox<ShareLimit.Action> shareAction;

    SettingsWindow(Settings settings) {
        this.settings = settings;
        build();
        installTableMenus();
        // A setting changed elsewhere (the main window's View menu, the palette, the web API, sync)
        // reaches this window at once (SET-05).
        settings.addSavedListener(() -> javafx.application.Platform.runLater(this::savedElsewhere));
    }

    /** The preferences as this window last showed them or wrote them. */
    private Map<String, String> shown = Map.of();

    /**
     * FX thread, after a save: while this window shows, a preference that differs from what it last
     * showed or wrote was changed elsewhere, and the controls are reloaded. A change made here moved
     * the record first ({@link #savedHere}), so a row being edited is never redrawn under the person.
     */
    void savedElsewhere() {
        if (!stage.isShowing() || loading) return;
        if (showsNow().equals(shown)) return;
        reload();
    }

    /**
     * What this window's rows show: the keys Reset owns and the key bindings. A key the main window
     * keeps on its own (a column layout written as the rows' density changes) is not one of them.
     */
    private Map<String, String> showsNow() {
        Map<String, String> out = ownedValues();
        settings.preferences().forEach((key, value) -> {
            if (key.startsWith("keys.")) out.put(key, value);
        });
        return out;
    }

    /** Every write of this window's: the record of what it shows moved, then the save off the FX thread. */
    private void savedHere() {
        shown = showsNow();
        settings.saveLater();
    }

    /**
     * The Settings tables' actions, each a command of the window's registry (KBD-01, MENU-05): the
     * buttons under a table, its right-click menu and the command run the same method. By id, with the
     * page the command opens before it acts.
     */
    static final Map<String, Category> TABLE_ACTIONS = tableActionPages();

    private static Map<String, Category> tableActionPages() {
        Map<String, Category> pages = new java.util.LinkedHashMap<>();
        for (String id : List.of("settings.categories.remove", "settings.tags.remove")) pages.put(id, Category.LABELS);
        for (String id : List.of("settings.watch.add", "settings.watch.edit", "settings.watch.remove"))
            pages.put(id, Category.WATCH);
        for (String id : List.of(
                "settings.feeds.add",
                "settings.feeds.edit",
                "settings.feeds.remove",
                "settings.feeds.refresh",
                "settings.rules.add",
                "settings.rules.edit",
                "settings.rules.duplicate",
                "settings.rules.remove")) pages.put(id, Category.RSS);
        for (String id : List.of(
                "settings.providers.add",
                "settings.providers.edit",
                "settings.providers.remove",
                "settings.providers.test",
                "settings.definitions.toggle",
                "settings.definitions.reload",
                "settings.definitions.openFolder",
                "settings.definitions.export")) pages.put(id, Category.SEARCH);
        for (String id : List.of(
                "settings.profiles.add",
                "settings.profiles.edit",
                "settings.profiles.remove",
                "settings.profiles.test",
                "settings.profiles.useNext",
                "settings.profiles.switchNow")) pages.put(id, Category.ENGINE_PROFILES);
        return java.util.Collections.unmodifiableMap(pages);
    }

    /** What a table action does: the method its button calls. */
    private Runnable tableAction(String id) {
        return switch (id) {
            case "settings.categories.remove" -> this::deleteCategory;
            case "settings.tags.remove" -> this::deleteTag;
            case "settings.watch.add" -> this::addWatchFolder;
            case "settings.watch.edit" -> this::editWatchFolder;
            case "settings.watch.remove" -> this::removeWatchFolder;
            case "settings.feeds.add" -> () -> addRssFeed("");
            case "settings.feeds.edit" -> this::editRssFeed;
            case "settings.feeds.remove" -> this::removeRssFeed;
            case "settings.feeds.refresh" -> this::refreshFeedsNow;
            case "settings.rules.add" -> () -> addRule("", "");
            case "settings.rules.edit" -> this::editRule;
            case "settings.rules.duplicate" -> this::duplicateRule;
            case "settings.rules.remove" -> this::removeRule;
            case "settings.providers.add" -> this::addSearchProvider;
            case "settings.providers.edit" -> this::editSearchProvider;
            case "settings.providers.remove" -> this::removeSearchProvider;
            case "settings.providers.test" -> this::testSearchProvider;
            case "settings.definitions.toggle" -> this::toggleDefinition;
            case "settings.definitions.reload" -> this::reloadDefinitionsPressed;
            case "settings.definitions.openFolder" -> () -> openDefinitionFolder.run();
            case "settings.definitions.export" -> this::exportDefinitionsPressed;
            case "settings.profiles.add" -> this::addProfile;
            case "settings.profiles.edit" -> this::editProfile;
            case "settings.profiles.remove" -> this::removeProfile;
            case "settings.profiles.test" -> this::testProfile;
            case "settings.profiles.useNext" -> this::useProfileNext;
            case "settings.profiles.switchNow" -> this::switchProfileNow;
            default -> throw new IllegalArgumentException("no table action " + id);
        };
    }

    /** Refresh: the selected feed now, or every feed when none is selected. */
    private void refreshFeedsNow() {
        if (rssService == null) return;
        Feed selected = rssTable.getSelectionModel().getSelectedItem();
        if (selected == null) rssService.refreshAll();
        else rssService.refresh(selected.id());
    }

    /** The rule dialog while it is open, for the window's commands on its lists; else null. */
    @Nullable
    RuleDialog openRuleDialog() {
        return ruleDialog;
    }

    /**
     * The setting row titled {@code key} on {@code page}, shown (SET-06): the page opened with the search
     * cleared, the row scrolled to, and its box flipped or its field given the keyboard. The palette's
     * setting commands come here once the window shows.
     */
    void revealRow(String key, Category page) {
        String title = tr(key);
        Row row = null;
        for (Row r : rows) {
            if (r.category() == page && r.keywords().startsWith(title + " | ")) {
                row = r;
                break;
            }
        }
        if (row == null) return;
        search.setText("");
        selectPage(page.name());
        Node line = row.node();
        javafx.application.Platform.runLater(() -> {
            scrollTo(line);
            Control control = firstControl(line);
            if (control instanceof CheckBox box && !box.isDisabled()) box.fire();
            if (control != null) control.requestFocus();
        });
    }

    /** The first control a person sets in {@code node}: the row's box, field or picker. */
    private static @Nullable Control firstControl(Node node) {
        if (node instanceof Control c && !(node instanceof Label)) return c;
        if (node instanceof javafx.scene.Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Control found = firstControl(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The page's scroll moved so {@code node} is in view. */
    private static void scrollTo(Node node) {
        for (Node up = node.getParent(); up != null; up = up.getParent()) {
            if (up instanceof javafx.scene.control.ScrollPane pane && pane.getContent() != null) {
                double y =
                        pane.getContent().sceneToLocal(node.localToScene(0, 0)).getY();
                double room = pane.getContent().getBoundsInLocal().getHeight()
                        - pane.getViewportBounds().getHeight();
                if (room > 0) pane.setVvalue(Math.clamp(y / room, 0, 1));
                return;
            }
        }
    }

    /** Every row's page and title, as "PAGE title": the test's (SET-06). */
    List<String> rowTitlesForTest() {
        return rows.stream()
                .map(r -> r.category().name() + " " + r.keywords().split(" \\| ", 2)[0])
                .toList();
    }

    /** Runs table action {@code id}, the window's command for it having opened its page. */
    void runTableAction(String id) {
        tableAction(id).run();
    }

    /** Each table's right-click menu: its buttons' actions, by the same methods (MENU-05). */
    private void installTableMenus() {
        tableMenu(categoryTable, "settings.categories.remove", tr("common.remove"));
        tableMenu(tagList, "settings.tags.remove", tr("common.remove"));
        tableMenu(
                watchTable,
                "settings.watch.add",
                tr("settings.table.add"),
                "settings.watch.edit",
                tr("common.edit"),
                "settings.watch.remove",
                tr("common.remove"));
        tableMenu(
                rssTable,
                "settings.feeds.add",
                tr("settings.table.add"),
                "settings.feeds.edit",
                tr("common.edit"),
                "settings.feeds.remove",
                tr("common.remove"),
                "settings.feeds.refresh",
                tr("settings.rss.refresh"));
        tableMenu(
                rulesTable,
                "settings.rules.add",
                tr("settings.table.add"),
                "settings.rules.edit",
                tr("common.edit"),
                "settings.rules.duplicate",
                tr("settings.rss.duplicate"),
                "settings.rules.remove",
                tr("common.remove"));
        tableMenu(
                searchTable,
                "settings.providers.add",
                tr("settings.table.add"),
                "settings.providers.edit",
                tr("common.edit"),
                "settings.providers.remove",
                tr("common.remove"),
                "settings.providers.test",
                tr("settings.search.test"));
        tableMenu(
                definitionTable,
                "settings.definitions.toggle",
                tr("settings.search.toggle"),
                "settings.definitions.reload",
                tr("settings.search.reload"),
                "settings.definitions.openFolder",
                tr("settings.search.openFolder"),
                "settings.definitions.export",
                tr("settings.search.export"));
        tableMenu(
                profileTable,
                "settings.profiles.add",
                tr("settings.table.add"),
                "settings.profiles.edit",
                tr("common.edit"),
                "settings.profiles.remove",
                tr("common.remove"),
                "settings.profiles.test",
                tr("settings.engine.test"),
                "settings.profiles.useNext",
                tr("settings.engine.useNext"),
                "settings.profiles.switchNow",
                tr("settings.engine.switchNow"));
    }

    /** A right-click menu on {@code target}: rows of (command id, row text) pairs, each running its action. */
    private void tableMenu(javafx.scene.control.Control target, String... idsAndTexts) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        for (int i = 0; i < idsAndTexts.length; i += 2) {
            Runnable action = tableAction(idsAndTexts[i]);
            javafx.scene.control.MenuItem item =
                    ContextMenus.tag(new javafx.scene.control.MenuItem(idsAndTexts[i + 1]), idsAndTexts[i]);
            item.setOnAction(e -> action.run());
            menu.getItems().add(item);
        }
        target.setContextMenu(ContextMenus.register(menu));
    }

    /** Types into the search box as the user would, so a capture can reach any row. */
    void searchForCapture(String query) {
        search.setText(query);
    }

    /** Selects a page by its enum name, so a capture can photograph it whole. */
    void selectPageForCapture(String name) {
        selectPage(name);
    }

    /** Shows the page whose category is named so (any case): Help → Keyboard Shortcuts opens KEYBOARD. */
    void selectPage(String name) {
        for (Category category : Category.values()) {
            if (category.name().equalsIgnoreCase(name))
                sidebar.getSelectionModel().select(category);
        }
    }

    Scene scene() {
        return stage.getScene();
    }

    boolean isShowing() {
        return stage.isShowing();
    }

    void show(Window owner) {
        if (owner != null && stage.getOwner() == null) {
            stage.initOwner(owner);
            stage.initModality(Modality.NONE);
        }
        if (rssReloadOwed && !stage.isShowing()) {
            stage.setOnShown(e -> {
                stage.setOnShown(null);
                reloadRss();
            });
        }
        if (stage.isShowing()) {
            stage.toFront();
            stage.requestFocus();
            return;
        }
        // A search is for the visit it was typed in: the window opens again on every row.
        search.clear();
        reload();
        stage.show();
    }

    // ---------------------------------------------------------------- shell

    @Initializer // from the constructor
    private void build() {
        stage.setTitle(tr("settings.title", AppInfo.NAME));
        for (Category category : Category.values()) pages.put(category, buildPage(category));

        search.setPromptText(tr("settings.searchBox.prompt"));
        Accessible.name(search, tr("settings.searchBox.prompt"));
        search.textProperty().addListener((o, old, value) -> filter(value));
        VBox.setMargin(search, new Insets(0, 0, 8, 0));

        sidebar.setPrefWidth(sidebarWidth());
        sidebar.setMinWidth(150);
        sidebar.getStyleClass().add("settings-sidebar");
        Accessible.name(sidebar, tr("a11y.settingsPages"));
        sidebar.setCellFactory(list -> new SidebarCell());
        sidebar.getItems().setAll(sidebarItems());
        sidebar.getSelectionModel().selectedItemProperty().addListener((o, old, item) -> {
            if (item instanceof Category category) showPage(category);
        });

        pageHost.setPadding(new Insets(4, 0, 0, PAGE_GUTTER));
        pageHost.setAlignment(Pos.TOP_LEFT);

        Button reset = new Button(tr("settings.reset"));
        reset.setOnAction(e -> resetToDefaults());
        Button close = new Button(tr("common.close"));
        close.setOnAction(e -> stage.hide());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8, reset, spacer, close);
        footer.setPadding(new Insets(12, 0, 0, 0));
        footer.setAlignment(Pos.CENTER_LEFT);

        BorderPane body = new BorderPane();
        body.setLeft(sidebar);
        body.setCenter(pageHost);

        VBox root = new VBox(search, body, footer);
        VBox.setVgrow(body, Priority.ALWAYS);
        root.setPadding(new Insets(14));

        javafx.geometry.Rectangle2D visible = javafx.stage.Screen.getPrimary().getVisualBounds();
        Scene scene =
                new Scene(root, Math.min(900, visible.getWidth() * 0.9), Math.min(640, visible.getHeight() * 0.9));
        scene.getStylesheets().add(UiZoom.sheet("app.css"));
        scene.getStylesheets().add(UiZoom.sheet("settings.css"));
        Fonts.installUiFont(scene);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() != KeyCode.ESCAPE) return;
            if (escapeClears(search.getText())) search.clear();
            else stage.hide();
            e.consume();
        });
        stage.setScene(scene);
        DialogFit.install(stage);
        selectFirstVisible();
    }

    private List<Object> sidebarItems() {
        List<Object> items = new ArrayList<>();
        Group current = null;
        for (Category category : Category.values()) {
            if (engineHiddenPages.contains(category)) continue;
            if (category.group != current) {
                current = category.group;
                items.add(current);
            }
            items.add(category);
        }
        return items;
    }

    /** Group headers are labels, not choices — they must not be selectable or clickable. */
    /**
     * Wide enough for the longest page title in the interface language (German's "Warteschlange und
     * Verteilungslimits" is twice the English), never narrower than the 190 the English layout had,
     * so no title is cut and the list never grows a horizontal scrollbar.
     */
    private static double sidebarWidth() {
        double widest = 0;
        for (Category category : Category.values()) {
            javafx.scene.text.Text text = new javafx.scene.text.Text(category.title());
            widest = Math.max(widest, text.getLayoutBounds().getWidth());
        }
        // The cell's 20 + 10 padding, the glyph and its gap, and room for the list's own border.
        return Math.max(190, Math.ceil(widest) + 30 + Icons.MENU_SIZE + 8 + 14);
    }

    private final class SidebarCell extends ListCell<Object> {
        @Override
        protected void updateItem(Object item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("settings-group-header", "settings-sidebar-item", "settings-dimmed");
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setDisable(false);
                setMouseTransparent(false);
                return;
            }
            if (item instanceof Group group) {
                setText(group.title().toUpperCase(Locale.ROOT));
                setGraphic(null);
                getStyleClass().add("settings-group-header");
                setMouseTransparent(true);
                setDisable(false);
            } else {
                Category category = (Category) item;
                setText(category.title());
                // A square box per glyph, so the titles line up whatever each glyph's own width.
                Icons.Glyph icon = Icons.forSettingsPage(category.id);
                StackPane glyph = icon == null ? new StackPane() : new StackPane(icon.at(Icons.MENU_SIZE));
                glyph.setMinSize(Icons.MENU_SIZE, Icons.MENU_SIZE);
                glyph.setMaxSize(Icons.MENU_SIZE, Icons.MENU_SIZE);
                setGraphic(glyph);
                getStyleClass().add("settings-sidebar-item");
                setMouseTransparent(false);
                boolean dimmed = hiddenCategories.contains(category);
                setDisable(dimmed);
                if (dimmed) getStyleClass().add("settings-dimmed");
            }
        }
    }

    private void showPage(Category category) {
        pageHost.getChildren().setAll(pages.get(category));
    }

    private void selectFirstVisible() {
        for (Object item : sidebar.getItems()) {
            if (item instanceof Category category && !hiddenCategories.contains(category)) {
                sidebar.getSelectionModel().select(item);
                return;
            }
        }
    }

    // ---------------------------------------------------------------- reset

    /** What a Reset re-applies only when its key changed, since each one acts on the desktop. */
    enum ResetHook {
        THEME,
        TRAY,
        HANDLER,
        BADGE,
        AUTOSTART
    }

    /** The hooks a Reset must run, from the owned keys' values before and after it (null: unset). */
    static Set<ResetHook> resetHooks(Map<String, String> before, Map<String, String> after) {
        Set<ResetHook> hooks = java.util.EnumSet.noneOf(ResetHook.class);
        java.util.function.Predicate<String> changed =
                key -> !java.util.Objects.equals(before.get(key), after.get(key));
        if (changed.test(Settings.THEME)) hooks.add(ResetHook.THEME);
        if (changed.test(Settings.UI_TRAY) || changed.test(Settings.UI_CLOSE_TO_TRAY)) hooks.add(ResetHook.TRAY);
        if (changed.test(Settings.OS_HANDLER)) hooks.add(ResetHook.HANDLER);
        if (changed.test(Settings.OS_BADGE)) hooks.add(ResetHook.BADGE);
        if (changed.test(Settings.OS_AUTOSTART_IN_TRAY)) hooks.add(ResetHook.AUTOSTART);
        return hooks;
    }

    private Map<String, String> ownedValues() {
        Map<String, String> values = new java.util.HashMap<>();
        for (String key : OWNED_KEYS) values.put(key, settings.raw(key));
        return values;
    }

    /**
     * Footer's Reset, after a confirm: every owned key back to its default, the controls
     * reloaded, and everything those keys drive re-applied, as a live edit of each would have.
     */
    private void resetToDefaults() {
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, tr("settings.reset.question"));
        ask.setTitle(tr("settings.reset"));
        ask.setHeaderText(tr("settings.reset.header"));
        ask.initOwner(stage);
        DialogPanes.styled(ask.getDialogPane());
        ButtonType yes = RemoveConfirm.destructive(ask, tr("settings.reset"));
        if (ask.showAndWait().orElse(null) != yes) return;
        Map<String, String> before = ownedValues();
        settings.reset(OWNED_KEYS);
        settings.replaceKeyBindings(Map.of());
        savedHere();
        Set<ResetHook> hooks = resetHooks(before, ownedValues());
        reload();
        if (hooks.contains(ResetHook.THEME)) {
            Theme.forSetting(settings.theme()).apply();
        }
        onAppearanceChanged.run();
        onKeysChanged.run();
        onEngineSettingsChanged.run();
        onIpFilterChanged.accept(false);
        if (hooks.contains(ResetHook.TRAY)) onTrayChanged.run();
        if (hooks.contains(ResetHook.HANDLER)) onHandlerChanged.run();
        if (hooks.contains(ResetHook.BADGE)) onBadgeChanged.run();
        if (hooks.contains(ResetHook.AUTOSTART) && autostart.isSelected()) writeAutostart(true);
    }

    // ---------------------------------------------------------------- start at login

    /** Counts the reads and writes of the entry, so a late answer never draws over a newer one. */
    private int autostartTurn;

    /** FX thread. The box disabled while the entry is read on a virtual thread, then drawn from it. */
    private void readAutostart() {
        int turn = ++autostartTurn;
        Autostart entry = autostartEntry;
        autostart.setDisable(true);
        Thread.ofVirtual().name("autostart-read").start(() -> {
            Autostart.Result state = entry.state();
            javafx.application.Platform.runLater(() -> showAutostart(turn, state));
        });
    }

    /** FX thread. Writes the entry (or removes it) and draws what is true afterwards. */
    private void writeAutostart(boolean on) {
        int turn = ++autostartTurn;
        Autostart entry = autostartEntry;
        boolean inTray = settings.autostartInTray();
        autostart.setDisable(true);
        Thread.ofVirtual().name("autostart-write").start(() -> {
            Autostart.Result result = entry.set(on, inTray);
            Autostart.Result state = result == Autostart.Result.FAILED ? entry.state() : result;
            javafx.application.Platform.runLater(() -> {
                showAutostart(turn, state);
                onAutostartChanged.accept(result);
            });
        });
    }

    private void showAutostart(int turn, Autostart.Result state) {
        if (turn != autostartTurn) return;
        boolean wasLoading = loading;
        loading = true;
        try {
            autostart.setSelected(state == Autostart.Result.ON);
        } finally {
            loading = wasLoading;
        }
        autostart.setDisable(state == Autostart.Result.NOT_INSTALLED);
    }

    // ---------------------------------------------------------------- search

    /** Case-insensitive substring over a row's own keywords. */
    static boolean matches(String query, String keywords) {
        if (query == null || query.isBlank()) return true;
        return keywords.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * How well a row answers a query (SET-03, Pauta 6.2.0): by where it is found first, its title
     * above its description above the rest (the keywords, the card's heading and the page's name),
     * and within each by how, a whole word above a word's start above inside a word; 0 not at all.
     * {@code keywords} is {@code title | description | the rest}, or {@code title | the rest} for a
     * row with no description of its own. Only the order of the numbers means anything.
     */
    static int rank(String query, String keywords) {
        if (query == null || query.isBlank()) return 0;
        String q = query.trim().toLowerCase(Locale.ROOT);
        String[] parts = keywords.toLowerCase(Locale.ROOT).split(" \\| ", 3);
        int best = 0;
        for (int i = 0; i < parts.length; i++) {
            int weight = i == 0 ? 3 : (i == 1 && parts.length == 3) ? 2 : 1;
            int how = matchKind(parts[i], q);
            if (how > 0) best = Math.max(best, weight * 4 + how);
        }
        return best;
    }

    /** Pure: 3 when {@code q} is a whole word of {@code text}, 2 a word's start, 1 inside a word, 0 absent. */
    static int matchKind(String text, String q) {
        if (!text.contains(q)) return 0;
        String quoted = java.util.regex.Pattern.quote(q);
        String edge = "(?<![\\p{L}\\p{N}])";
        if (java.util.regex.Pattern.compile(edge + quoted + "(?![\\p{L}\\p{N}])")
                .matcher(text)
                .find()) return 3;
        if (java.util.regex.Pattern.compile(edge + quoted).matcher(text).find()) return 2;
        return 1;
    }

    /**
     * The page a search should show: the one holding the best-ranked row ({@link #rank}), the
     * earlier one in sidebar order on a tie; empty when nothing matches. "proxy" opened Sync, whose
     * description names the proxy password, ahead of Connection, whose rows are the proxy.
     *
     * @param rows each row's page and keywords, in sidebar order
     */
    static <P> java.util.Optional<P> bestPage(String query, List<Map.Entry<P, String>> rows) {
        P best = null;
        int bestRank = 0;
        for (Map.Entry<P, String> row : rows) {
            int r = rank(query, row.getValue());
            if (r > bestRank) {
                bestRank = r;
                best = row.getKey();
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    /** Escape in the window: a search in force is cleared first, and only then does it close. */
    static boolean escapeClears(String query) {
        return query != null && !query.isEmpty();
    }

    /** The search box's text and the page shown, for a capture. */
    /** Turns the Sync page's switch on or off, as a click does; for a capture. */
    void syncSwitchForCapture(boolean on) {
        selectPageForCapture("SYNC");
        syncEnabled.setSelected(on);
    }

    /** Types {@code url} into the Sync page's field and presses Enter; for a capture. */
    void syncUrlForCapture(String url) {
        selectPageForCapture("SYNC");
        syncUrl.setText(url);
        syncUrl.fireEvent(new javafx.event.ActionEvent());
    }

    /** Opens the Sync page and presses Create on GitHub with {@code name}, on the next pulse; for a capture. */
    void createSyncRepositoryForCapture(String name) {
        selectPageForCapture("SYNC");
        javafx.application.Platform.runLater(() -> createSyncRepository(name));
    }

    /** The Sync page as it stands: the switch, what is enabled, the URL, the status line; for a capture. */
    String syncStateForCapture() {
        if (syncUrl == null) return "";
        return "on=" + syncEnabled.isSelected() + " connected=" + settings.syncEnabled() + " url-field="
                + (syncUrl.isDisabled() ? "disabled" : "enabled") + " create="
                + (syncCreate.isDisabled() ? "disabled" : "enabled") + " sync-now="
                + (syncNow.isDisabled() ? "disabled" : "enabled") + " url-focused=" + syncUrl.isFocused() + " url=\""
                + syncUrl.getText() + "\" status=\""
                + syncStatus.getText().replace('\n', ' ') + "\"";
    }

    String searchStateForCapture() {
        Object page = sidebar.getSelectionModel().getSelectedItem();
        return "query=\"" + search.getText() + "\" page=" + (page instanceof Category c ? c.name() : "none");
    }

    /** Presses a key in the window, where the focus is, as a person would; for the capture hook. */
    void keyForCapture(KeyCode code) {
        Node target = stage.getScene().getFocusOwner() != null
                ? stage.getScene().getFocusOwner()
                : stage.getScene().getRoot();
        target.fireEvent(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    /** The visible rows' titles, for a capture. */
    List<String> visibleRowsForCapture() {
        List<String> out = new ArrayList<>();
        for (Row row : rows) if (row.node().isManaged()) out.add(row.keywords().split(" \\| ")[0]);
        return out;
    }

    private void filter(String query) {
        engineQuery = query == null ? "" : query;
        hiddenCategories.clear();
        Set<Category> withHits = new LinkedHashSet<>();
        for (Row row : rows) {
            boolean visible = matches(query, row.keywords()) && !engineHiddenRows.contains(row.node());
            row.node().setVisible(visible);
            row.node().setManaged(visible);
            if (visible) withHits.add(row.category());
        }
        // A section whose every row is filtered out would otherwise leave a stray heading behind.
        for (Row row : rows) {
            VBox section = row.section();
            boolean any = section.getChildren().stream().skip(1).anyMatch(Node::isManaged);
            section.setVisible(any);
            section.setManaged(any);
        }
        for (Category category : Category.values()) {
            if (!withHits.contains(category)) hiddenCategories.add(category);
        }
        sidebar.refresh();
        // A search shows the page that answers it best; with none, the page shown stays if it can.
        List<Map.Entry<Category, String>> visibleRows = rows.stream()
                .filter(row -> !engineHiddenRows.contains(row.node()))
                .filter(row -> !engineHiddenPages.contains(row.category()))
                .sorted(java.util.Comparator.comparing(Row::category))
                .map(row -> Map.entry(row.category(), row.keywords()))
                .toList();
        java.util.Optional<Category> best = bestPage(query, visibleRows);
        if (best.isPresent()) {
            sidebar.getSelectionModel().select(best.get());
            return;
        }
        Object selected = sidebar.getSelectionModel().getSelectedItem();
        if (!(selected instanceof Category category) || hiddenCategories.contains(category)) selectFirstVisible();
    }

    // ---------------------------------------------------------------- page building

    private static final double PAGE_GUTTER = 14;

    private Region buildPage(Category category) {
        VBox page = new VBox(4);
        page.setFillWidth(true);
        switch (category) {
            case GENERAL -> buildGeneral(page);
            case KEYBOARD -> buildKeyboard(page);
            case ENGINE_PROFILES -> buildEngine(page);
            case ADDING -> buildAdding(page);
            case WATCH -> buildWatch(page);
            case AUTOMATION -> buildAutomation(page);
            case SEARCH -> buildSearch(page);
            case RSS -> buildRss(page);
            case CONNECTION -> buildConnection(page);
            case PROTOCOL -> buildProtocol(page);
            case IP_FILTER -> buildIpFilter(page);
            case SYNC -> buildSync(page);
            case REMOTE -> buildRemote(page);
            case LABELS -> buildLabels(page);
            case SPEED -> buildSpeed(page);
            case QUEUE -> buildQueue(page);
        }
        page.setPadding(new Insets(0, PAGE_GUTTER, 0, 0));
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return scroll;
    }

    private VBox section(VBox page, String title) {
        Label heading = new Label(title);
        heading.getStyleClass().add("settings-section-header");
        VBox box = new VBox(6, heading);
        box.setPadding(new Insets(10, 0, 10, 0));
        page.getChildren().add(box);
        return box;
    }

    /** A titled row with an explanatory line under it. The title leads the keywords, for captures. */
    private Node row(
            Category category, VBox section, String title, String description, Region control, String keywords) {
        return row(category, section, title, description, control, keywords, null);
    }

    /** A row the engine in use may lack: hidden by {@link #applyCapabilities} when it does. */
    private Node row(
            Category category,
            VBox section,
            String title,
            String description,
            Region control,
            String keywords,
            Engine.@Nullable Capability capability) {
        Label name = new Label(title);
        name.getStyleClass().add("settings-row-title");
        VBox text = new VBox(2, name);
        if (description != null && !description.isBlank()) {
            Label hint = new Label(description);
            hint.getStyleClass().add("settings-row-description");
            hint.setWrapText(true);
            text.getChildren().add(hint);
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        control.setMinWidth(Region.USE_PREF_SIZE);
        HBox line = new HBox(12, text, control);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("settings-row");
        Accessible.label(name, control); // the row's title names its control (ACC-01)
        section.getChildren().add(line);
        String hint = description == null ? "" : description;
        // The section's heading is a keyword of each of its rows: "proxy" finds the proxy's Host.
        String heading = section.getChildren().getFirst() instanceof Label l ? " " + l.getText() : "";
        // And the page's name: "speed" finds every row of the Speed page (SET-03).
        String page = " " + category.title();
        rows.add(
                new Row(category, line, title + " | " + hint + " | " + keywords + heading + page, section, capability));
        return line;
    }

    /**
     * FX thread. Hides the rows the engine has no capability for, and drops from the sidebar a
     * page left with no row; the search filter keeps them hidden. Everything comes back for an
     * engine that has it all.
     */
    void applyCapabilities(Engine.Capabilities caps) {
        boolean wasLoading = loading;
        loading = true;
        try {
            ShareLimit.Action chosen = shareAction.getValue();
            shareAction.getItems().setAll(CapabilityRules.shareActions(caps));
            shareAction.setValue(chosen);
        } finally {
            loading = wasLoading;
        }
        engineHiddenRows.clear();
        engineHiddenPages.clear();
        for (Row row : rows) {
            if (row.capability() != null && caps.lacks(row.capability())) engineHiddenRows.add(row.node());
        }
        for (Category category : Category.values()) {
            if (!CapabilityRules.pageShown(category.name(), caps)) {
                engineHiddenPages.add(category);
                continue;
            }
            boolean anyRow = false;
            boolean anyShown = false;
            for (Row row : rows) {
                if (row.category() != category) continue;
                anyRow = true;
                if (!engineHiddenRows.contains(row.node())) anyShown = true;
            }
            if (anyRow && !anyShown) engineHiddenPages.add(category);
        }
        Object selected = sidebar.getSelectionModel().getSelectedItem();
        sidebar.getItems().setAll(sidebarItems());
        filter(engineQuery);
        if (selected instanceof Category c && sidebar.getItems().contains(c))
            sidebar.getSelectionModel().select(c);
        else selectFirstVisible();
    }

    // ---------------------------------------------------------------- pages

    // ---------------------------------------------------------------- keyboard

    /** One command's row on the Keyboard page: its recording field, the line under it, and Reset. */
    private record KeyRow(Keybindings.Command command, TextField field, Label status, Button reset) {}

    private final Map<String, KeyRow> keyRows = new java.util.LinkedHashMap<>();

    private List<Keybindings.Command> keyCommands = List.of();
    /** The commands on the keymap in force, asked again when the keymap changes. */
    private java.util.function.Supplier<List<Keybindings.Command>> keyCommandsSource = List::of;
    /** The keymap the key bindings are laid over (KBD-09, KBD-11). */
    private ChoiceBox<String> keymap;

    private Map<String, javafx.scene.input.KeyCombination> keyDefaults = Map.of();
    /** Told after the key bindings changed; the main window moves every chord. */
    private Runnable onKeysChanged = () -> {};
    /** The Keyboard page, built empty with the others and filled by {@link #setKeyboard}. */
    private VBox keyboardPage;

    /** Where a recording field keeps a chord it was refused because another command has it. */
    private static final Object PENDING_TAKEOVER = new Object();

    /** The Reset All row; the commands' rows follow, under their menus, once {@link #setKeyboard} names them. */
    @Initializer // build() makes every page
    private void buildKeyboard(VBox page) {
        keyboardPage = page;
        VBox all = section(page, tr("settings.keys.section"));
        keymap = new ChoiceBox<>();
        keymap.getItems().addAll(Keymap.PRESETS);
        keymap.setConverter(new StringConverter<>() {
            @Override
            public String toString(@Nullable String id) {
                return id == null ? "" : Keymap.name(id);
            }

            @Override
            public String fromString(String s) {
                return s;
            }
        });
        keymap.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setKeymap(now);
            savedHere();
            refreshKeyDefaults();
            reloadKeys();
            onKeysChanged.run();
        });
        row(
                Category.KEYBOARD,
                all,
                tr("settings.keys.keymap"),
                tr("settings.keys.keymap.desc"),
                keymap,
                tr("settings.keys.keymap.keywords"));
        Button resetAll = new Button(tr("settings.keys.resetAll"));
        resetAll.setOnAction(e -> confirmResetKeys());
        row(
                Category.KEYBOARD,
                all,
                tr("settings.keys.resetAll.title"),
                tr("settings.keys.resetAll.desc"),
                resetAll,
                tr("settings.keys.keywords"));
    }

    /**
     * Every rebindable command, a row each, under the menu it lives in, so the settings search
     * finds "recheck" the way it finds "port". The main window's table, since its menus are what
     * define them; given once, after the menus are built.
     *
     * <p>Recording is Termina's: focusing a field starts it, the next chord pressed is written
     * through at once. A chord another command has is not taken on the first press: the row says
     * whose it is, and the same chord again moves it, which keeps the whole exchange on the
     * keyboard. Backspace or Delete on its own removes the chord.
     */
    void setKeyboard(java.util.function.Supplier<List<Keybindings.Command>> commands, Runnable onChanged) {
        keyCommandsSource = commands;
        refreshKeyDefaults();
        onKeysChanged = onChanged;
        Map<String, VBox> sections = new java.util.LinkedHashMap<>();
        for (Keybindings.Command command : keyCommands) {
            VBox section = sections.computeIfAbsent(command.group(), group -> section(keyboardPage, group));
            keyRow(section, command);
        }
        reloadKeys();
        filter(engineQuery);
    }

    private void keyRow(VBox section, Keybindings.Command command) {
        TextField field = new TextField();
        field.setEditable(false);
        field.setPrefWidth(170);
        field.getStyleClass().add("shortcut-capture");
        field.setPromptText(tr("settings.keys.recording"));
        Label status = new Label();
        status.getStyleClass().add("settings-row-description");
        status.setWrapText(true);
        status.setMaxWidth(260);
        showKeyStatus(status, null, false);
        Button reset = new Button(tr("settings.keys.reset"));
        reset.setOnAction(e -> resetKey(command.id()));
        KeyRow row = new KeyRow(command, field, status, reset);
        keyRows.put(command.id(), row);

        // Recording: the field empties so its prompt says what to do, and fills again with the
        // chord in force when the focus leaves, whether or not anything was recorded.
        field.focusedProperty().addListener((o, was, focused) -> {
            field.getProperties().remove(PENDING_TAKEOVER);
            if (focused) {
                field.setText("");
            } else {
                field.setText(keyText(command.id()));
                showKeyStatus(status, null, false);
            }
        });
        field.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> onKeyRecorded(row, e));

        HBox fieldRow = new HBox(6, field, reset);
        fieldRow.setAlignment(Pos.CENTER_LEFT);
        VBox control = new VBox(2, fieldRow, status);
        Node line = row(
                Category.KEYBOARD,
                section,
                command.label(),
                "",
                control,
                command.group() + " " + command.id() + " " + tr("settings.keys.keywords"),
                CapabilityRules.forCommand(command.id()).orElse(null));
        // Sixty of them, with no description: the ordinary row's padding made the page screens
        // long, and its top-aligned title sat above the field it names.
        line.getStyleClass().add("settings-key-row");
        ((VBox) ((HBox) line).getChildren().getFirst()).setAlignment(Pos.CENTER_LEFT);
    }

    private void onKeyRecorded(KeyRow row, javafx.scene.input.KeyEvent e) {
        boolean modified = e.isControlDown() || e.isAltDown() || e.isMetaDown();
        // Tab and Shift+Tab leave the field, as they do everywhere; Ctrl+Tab is a chord.
        if (e.getCode() == KeyCode.TAB && !modified) return;
        // Escape closes the window, as it does from any other row.
        if (e.getCode() == KeyCode.ESCAPE && !modified) return;
        e.consume();
        TextField field = row.field();
        String id = row.command().id();
        if (!modified && (e.getCode() == KeyCode.BACK_SPACE || e.getCode() == KeyCode.DELETE)) {
            writeKeys(KeybindingEdits.clear(keyDefaults, settings.keyBindings(), id));
            field.setText(keyText(id));
            showKeyStatus(row.status(), null, false);
            return;
        }
        switch (ShortcutCapture.decide(e.getCode(), e.isControlDown(), e.isAltDown(), e.isMetaDown())) {
            case IGNORE -> {}
            case NEEDS_MODIFIER -> showKeyStatus(row.status(), tr("settings.keys.needsModifier"), true);
            case OK -> {
                javafx.scene.input.KeyCombination chord = ShortcutCapture.combination(e);
                if (chord == null) return; // decide said OK, so there is one
                String fixed = ShortcutCapture.fixedOwner(chord, Keybindings.MAC);
                if (fixed != null) {
                    showKeyStatus(row.status(), tr("settings.keys.fixed", chord.getDisplayText()), true);
                    return;
                }
                String holder = KeybindingEdits.conflict(effectiveKeys(), chord, id, Keybindings.MAC);
                Object pending = field.getProperties().get(PENDING_TAKEOVER);
                if (holder != null
                        && !(pending instanceof javafx.scene.input.KeyCombination p
                                && Keybindings.same(p, chord, Keybindings.MAC))) {
                    field.getProperties().put(PENDING_TAKEOVER, chord);
                    showKeyStatus(
                            row.status(), tr("settings.keys.taken", chord.getDisplayText(), labelOf(holder)), true);
                    return;
                }
                field.getProperties().remove(PENDING_TAKEOVER);
                writeKeys(KeybindingEdits.rebind(keyDefaults, settings.keyBindings(), id, chord, Keybindings.MAC));
                field.setText(chord.getDisplayText());
                showKeyStatus(row.status(), null, false);
            }
        }
    }

    /**
     * Puts one command back on its default. When another command has that chord now, asks first:
     * that command is left with none, and a Reset that quietly unbinds something else is how the
     * user finds out a chord has stopped working.
     */
    private void resetKey(String id) {
        Map<String, String> stored = settings.keyBindings();
        String holder = KeybindingEdits.taken(keyDefaults, stored, id, Keybindings.MAC);
        if (holder != null
                && !confirmKeys(
                        tr("settings.keys.reset"),
                        tr(
                                "settings.keys.resetTaken.title",
                                java.util.Optional.ofNullable(keyDefaults.get(id))
                                        .map(javafx.scene.input.KeyCombination::getDisplayText)
                                        .orElse(tr("settings.keys.none"))),
                        tr("settings.keys.resetTaken.detail", labelOf(holder), labelOf(id)))) {
            return;
        }
        writeKeys(KeybindingEdits.reset(keyDefaults, stored, id, Keybindings.MAC));
    }

    private void confirmResetKeys() {
        if (confirmKeys(
                tr("settings.keys.resetAll"),
                tr("settings.keys.resetAll.confirmTitle"),
                tr("settings.keys.resetAll.confirmDetail"))) {
            writeKeys(Map.of());
        }
    }

    private boolean confirmKeys(String title, String header, String detail) {
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, detail);
        ask.setTitle(title);
        ask.setHeaderText(header);
        ask.initOwner(stage);
        DialogPanes.styled(ask.getDialogPane());
        // The title is the action's verb: Reset All Shortcuts, Reset.
        ButtonType yes = RemoveConfirm.destructive(ask, title);
        return ask.showAndWait().orElse(null) == yes;
    }

    /** One write and one change: the rows reload, the window moves every chord. */
    private void writeKeys(Map<String, String> stored) {
        settings.replaceKeyBindings(stored);
        savedHere();
        reloadKeys();
        onKeysChanged.run();
    }

    private Map<String, javafx.scene.input.KeyCombination> effectiveKeys() {
        return Keybindings.resolve(keyDefaults, settings.keyBindings(), Keybindings.MAC);
    }

    /** The chord a command is on, as the platform writes it, or "None". */
    private String keyText(String id) {
        javafx.scene.input.KeyCombination chord = effectiveKeys().get(id);
        return chord == null ? tr("settings.keys.none") : chord.getDisplayText();
    }

    private String labelOf(String id) {
        for (Keybindings.Command command : keyCommands) {
            if (command.id().equals(id)) return command.label();
        }
        return id;
    }

    /** A refusal is red; a note is the warning colour. Hidden when null. */
    private static void showKeyStatus(Label status, @Nullable String message, boolean refusal) {
        status.setText(message == null ? "" : message);
        status.setStyle(refusal ? "-fx-text-fill: -state-error;" : "-fx-text-fill: -state-warning;");
        status.setVisible(message != null);
        status.setManaged(message != null);
    }

    /** The commands and their defaults on the keymap in force, after the keymap changed. */
    private void refreshKeyDefaults() {
        keyCommands = List.copyOf(keyCommandsSource.get());
        keyDefaults = Keybindings.defaults(keyCommands);
    }

    private void reloadKeys() {
        Map<String, javafx.scene.input.KeyCombination> effective = effectiveKeys();
        for (KeyRow row : keyRows.values()) {
            String id = row.command().id();
            // Not while recording: the empty field is the prompt.
            if (!row.field().isFocused()) {
                javafx.scene.input.KeyCombination chord = effective.get(id);
                row.field().setText(chord == null ? tr("settings.keys.none") : chord.getDisplayText());
            }
            // Disabled is also off the Tab order, which keeps the page to one stop per command.
            row.reset().setDisable(!KeybindingEdits.isChanged(keyDefaults, effective, id, Keybindings.MAC));
        }
    }

    /**
     * Presses chords into Keyboard rows' recording fields, as a hand would, and reports what each
     * row then shows: {@code recheck:Shortcut+Shift+K|Shortcut+Shift+K;limits:BS}, rows by id,
     * presses by {@code |} (the capture's actions are split on commas), chords in {@code
     * KeyCombination} notation, {@code BS} for a bare Backspace. For the capture hook.
     */
    String pressKeysForCapture(String spec) {
        StringBuilder out = new StringBuilder();
        for (String part : spec.split(";")) {
            int colon = part.indexOf(':');
            if (colon < 0) continue;
            KeyRow row = keyRows.get(com.torrenta.store.CommandRenames.current(
                    part.substring(0, colon).trim()));
            if (row == null) {
                out.append(part, 0, colon).append("=no such row; ");
                continue;
            }
            row.field().requestFocus();
            for (String token : part.substring(colon + 1).split("\\|")) {
                String t = token.trim();
                javafx.scene.input.KeyEvent press;
                if ("BS".equals(t)) {
                    press = new javafx.scene.input.KeyEvent(
                            javafx.scene.input.KeyEvent.KEY_PRESSED,
                            "",
                            "",
                            KeyCode.BACK_SPACE,
                            false,
                            false,
                            false,
                            false);
                } else if (Keybindings.parse(t) instanceof javafx.scene.input.KeyCodeCombination parsed
                        && Keybindings.normalize(parsed, Keybindings.MAC)
                                instanceof javafx.scene.input.KeyCodeCombination chord) {
                    press = new javafx.scene.input.KeyEvent(
                            javafx.scene.input.KeyEvent.KEY_PRESSED,
                            "",
                            "",
                            chord.getCode(),
                            chord.getShift() == javafx.scene.input.KeyCombination.ModifierValue.DOWN,
                            chord.getControl() == javafx.scene.input.KeyCombination.ModifierValue.DOWN,
                            chord.getAlt() == javafx.scene.input.KeyCombination.ModifierValue.DOWN,
                            chord.getMeta() == javafx.scene.input.KeyCombination.ModifierValue.DOWN);
                } else {
                    out.append(t).append("=unreadable; ");
                    continue;
                }
                javafx.event.Event.fireEvent(row.field(), press);
                out.append(row.command().id())
                        .append(' ')
                        .append(t)
                        .append(" -> [")
                        .append(row.field().getText())
                        .append("] ")
                        .append(row.status().isVisible() ? "\"" + row.status().getText() + "\"" : "-")
                        .append(row.reset().isDisabled() ? "" : " (reset on)")
                        .append("; ");
            }
        }
        return out.append("stored=").append(settings.keyBindings()).toString();
    }

    @Initializer // build() makes every page
    private void buildGeneral(VBox page) {
        VBox languageSection = section(page, tr("settings.general.language.section"));
        language = new ChoiceBox<String>();
        language.getItems().add(com.torrenta.i18n.Messages.SYSTEM);
        language.getItems().addAll(com.torrenta.i18n.Messages.available().keySet());
        language.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return code == null || com.torrenta.i18n.Messages.isAutomatic(code)
                        ? tr("settings.general.language.system")
                        : com.torrenta.i18n.Messages.languageName(code);
            }

            @Override
            public String fromString(String s) {
                return s;
            }
        });
        language.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setUiLanguage(now);
            savedHere();
        });
        row(
                Category.GENERAL,
                languageSection,
                tr("settings.general.language"),
                tr("settings.general.language.desc"),
                language,
                tr("settings.general.language.keywords"));

        VBox appearance = section(page, tr("settings.general.appearance"));
        // First: it decides how much of the rest of the window there is.
        simple = new SettingSwitch();
        simple.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setSimple(now);
            savedHere();
            onSimpleChanged.run();
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.simple"),
                tr("settings.general.simple.desc"),
                simple,
                tr("settings.general.simple.keywords"));
        theme = new ChoiceBox<>();
        theme.getItems().addAll(Theme.settingValues());
        theme.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(@Nullable String id) {
                return id == null ? "" : Theme.label(id);
            }

            @Override
            public String fromString(String label) {
                return label;
            }
        });
        theme.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setTheme(now);
            savedHere();
            // Global: every open window restyles, this one included, its frame and buttons too.
            Theme.forSetting(now).apply();
            onAppearanceChanged.run();
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.theme"),
                tr("settings.general.theme.desc"),
                theme,
                tr("settings.general.theme.keywords"));
        density = new ChoiceBox<>();
        density.getItems().addAll(Density.values());
        density.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setDensity(now.id());
            savedHere();
            onAppearanceChanged.run();
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.density"),
                tr("settings.general.density.desc"),
                density,
                tr("settings.general.density.keywords"));
        zoom = new ChoiceBox<>();
        for (int p = Settings.MIN_UI_ZOOM; p <= Settings.MAX_UI_ZOOM; p += UiZoom.STEP)
            zoom.getItems().add(p);
        zoom.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(@Nullable Integer percent) {
                return percent == null ? "" : tr("settings.general.zoom.percent", percent);
            }

            @Override
            public Integer fromString(String text) {
                throw new UnsupportedOperationException();
            }
        });
        zoom.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setUiZoom(now);
            savedHere();
            UiZoom.applySoon(now, p -> p == settings.uiZoom());
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.zoom"),
                tr("settings.general.zoom.desc"),
                zoom,
                tr("settings.general.zoom.keywords"));
        // Each a pair of keys: whether it shows and where, so hiding keeps the side.
        sidebarPlace = new ChoiceBox<>();
        sidebarPlace.getItems().addAll(SidebarPlace.values());
        sidebarPlace.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setSidebar(now.shown());
            if (now.shown()) settings.setSidebarSide(now.id());
            savedHere();
            onAppearanceChanged.run();
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.sidebarPlace"),
                tr("settings.general.sidebarPlace.desc"),
                sidebarPlace,
                tr("settings.general.sidebarPlace.keywords"));
        detailPlace = new ChoiceBox<>();
        detailPlace.getItems().addAll(DetailPlace.values());
        detailPlace.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setDetailVisible(now.shown());
            if (now.shown()) settings.setDetailSide(now.id());
            savedHere();
            onAppearanceChanged.run();
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.detailPlace"),
                tr("settings.general.detailPlace.desc"),
                detailPlace,
                tr("settings.general.detailPlace.keywords"));
        stateColors = new SettingSwitch();
        stateColors.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setStateColors(now);
            savedHere();
            onAppearanceChanged.run();
        });
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.stateColors"),
                tr("settings.general.stateColors.desc"),
                stateColors,
                tr("settings.general.stateColors.keywords"));
        extendedWindow = new SettingSwitch();
        extendedWindow.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setExtendedWindow(now);
            savedHere();
            onAppearanceChanged.run();
        });
        // Not offered on macOS: the menu belongs to the system menu bar there, so the setting could
        // only ever be a switch that does nothing. Disabled rather than hidden, so the note still
        // explains why.
        extendedWindow.setDisable(!ExtendedWindow.supportedOn(com.torrenta.Os.name()));
        row(
                Category.GENERAL,
                appearance,
                tr("settings.general.extendedWindow"),
                tr("settings.general.extendedWindow.desc"),
                extendedWindow,
                tr("settings.general.extendedWindow.keywords"));

        VBox trayBox = section(page, tr("settings.general.systemTray"));
        tray = new SettingSwitch();
        tray.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setTray(now);
            savedHere();
            onTrayChanged.run();
        });
        row(
                Category.GENERAL,
                trayBox,
                tr("settings.general.trayIcon"),
                tr("settings.general.trayIcon.desc"),
                tray,
                tr("settings.general.trayIcon.keywords"));
        closeToTray = new SettingSwitch();
        closeToTray.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setCloseToTray(now);
            savedHere();
        });
        // Bound, never set: setDisable on a bound property throws.
        closeToTray.disableProperty().bind(tray.selectedProperty().not());
        row(
                Category.GENERAL,
                trayBox,
                tr("settings.general.closeToTray"),
                tr("settings.general.closeToTray.desc"),
                closeToTray,
                tr("settings.general.closeToTray.keywords"));

        VBox desktop = section(page, tr("settings.general.operatingSystem"));
        osHandler = new SettingSwitch();
        osHandler.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setOsHandler(now);
            savedHere();
            onHandlerChanged.run();
        });
        row(
                Category.GENERAL,
                desktop,
                tr("settings.general.osHandler"),
                tr("settings.general.osHandler.desc"),
                osHandler,
                tr("settings.general.osHandler.keywords"));
        osBadge = new SettingSwitch();
        osBadge.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setOsBadge(now);
            savedHere();
            onBadgeChanged.run();
        });
        row(
                Category.GENERAL,
                desktop,
                tr("settings.general.osBadge"),
                tr("settings.general.osBadge.desc"),
                osBadge,
                tr("settings.general.osBadge.keywords"));
        autostart = new SettingSwitch();
        // Not a setting: the box shows the entry, read off the FX thread, and a click writes it.
        autostart.setDisable(true);
        autostart.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            writeAutostart(now);
        });
        row(
                Category.GENERAL,
                desktop,
                tr("settings.general.autostart"),
                tr("settings.general.autostart.desc"),
                autostart,
                tr("settings.general.autostart.keywords"));
        autostartInTray = new SettingSwitch();
        autostartInTray.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setAutostartInTray(now);
            savedHere();
            // The entry carries the argument, so one that runs is written again.
            if (autostart.isSelected()) writeAutostart(true);
        });
        // Bound, never set: setDisable on a bound property throws.
        autostartInTray
                .disableProperty()
                .bind(autostart.selectedProperty().not().or(autostart.disableProperty()));
        row(
                Category.GENERAL,
                desktop,
                tr("settings.general.autostartInTray"),
                tr("settings.general.autostartInTray.desc"),
                autostartInTray,
                tr("settings.general.autostartInTray.keywords"));

        VBox downloads = section(page, tr("settings.general.downloads"));
        downloadDir = new TextField();
        downloadDir.setPrefColumnCount(28);
        TextCommit.onEnterOrBlur(downloadDir, () -> loading, now -> {
            if (loading || now.isBlank()) return;
            settings.downloadDir(Path.of(now.trim()));
            savedHere();
        });
        Button browse = new Button(tr("common.browse"));
        browse.setOnAction(e -> {
            FolderChooser.pick(
                    stage,
                    tr("settings.general.downloadDir"),
                    downloadDir.getText(),
                    chosen -> downloadDir.setText(chosen.getAbsolutePath()));
        });
        row(
                Category.GENERAL,
                downloads,
                tr("settings.general.downloadDir"),
                tr("settings.general.downloadDir.desc"),
                new HBox(6, downloadDir, browse),
                tr("settings.general.downloadDir.keywords"),
                Engine.Capability.LOCAL_FILES);
        removeToTrash = new SettingSwitch();
        removeToTrash.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setRemoveToTrash(now);
            savedHere();
        });
        row(
                Category.GENERAL,
                downloads,
                tr("settings.general.removeToTrash"),
                tr("settings.general.removeToTrash.desc"),
                removeToTrash,
                tr("settings.general.removeToTrash.keywords"),
                Engine.Capability.LOCAL_FILES);

        incompleteEnabled = new SettingSwitch();
        incompleteEnabled.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setIncompleteEnabled(now);
            savedHere();
        });
        incompleteDir = new TextField();
        incompleteDir.setPrefColumnCount(22);
        TextCommit.onEnterOrBlur(incompleteDir, () -> loading, now -> {
            if (loading || now.isBlank()) return;
            settings.setIncompleteDir(Path.of(now.trim()));
            savedHere();
        });
        incompleteDir
                .disableProperty()
                .bind(incompleteEnabled.selectedProperty().not());
        Button browseIncomplete = new Button(tr("common.browse"));
        browseIncomplete
                .disableProperty()
                .bind(incompleteEnabled.selectedProperty().not());
        browseIncomplete.setOnAction(e -> {
            FolderChooser.pick(
                    stage,
                    tr("settings.general.incompleteDir"),
                    incompleteDir.getText(),
                    chosen -> incompleteDir.setText(chosen.getAbsolutePath()));
        });
        HBox incompleteRow = new HBox(6, incompleteEnabled, incompleteDir, browseIncomplete);
        incompleteRow.setAlignment(Pos.CENTER_LEFT);
        row(
                Category.GENERAL,
                downloads,
                tr("settings.general.incompleteDir"),
                tr("settings.general.incompleteDir.desc"),
                incompleteRow,
                tr("settings.general.incompleteDir.keywords"),
                Engine.Capability.STORAGE_OPTIONS);
        partSuffix = new SettingSwitch();
        partSuffix.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setPartSuffix(now);
            savedHere();
        });
        row(
                Category.GENERAL,
                downloads,
                tr("settings.general.partSuffix"),
                tr("settings.general.partSuffix.desc"),
                partSuffix,
                tr("settings.general.partSuffix.keywords"),
                Engine.Capability.STORAGE_OPTIONS);
        preallocate = new SettingSwitch();
        preallocate.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setPreallocate(now);
            savedHere();
        });
        row(
                Category.GENERAL,
                downloads,
                tr("settings.general.preallocate"),
                tr("settings.general.preallocate.desc"),
                preallocate,
                tr("settings.general.preallocate.keywords"),
                Engine.Capability.STORAGE_OPTIONS);

        VBox updates = section(page, tr("settings.general.updates"));
        updateCheck = new SettingSwitch();
        updateCheck.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setUpdateCheck(now);
            savedHere();
        });
        row(
                Category.GENERAL,
                updates,
                tr("settings.general.updateCheck"),
                tr("settings.general.updateCheck.desc"),
                updateCheck,
                tr("settings.general.updateCheck.keywords"));

        VBox diagnostics = section(page, tr("settings.general.diagnostics"));
        Button debugLog = new Button(tr("settings.general.debugLog.button"));
        debugLog.setOnAction(e -> showDebugLog.run());
        row(
                Category.GENERAL,
                diagnostics,
                tr("settings.general.debugLog"),
                tr("settings.general.debugLog.desc", DebugLog.FILE_NAME),
                debugLog,
                tr("settings.general.debugLog.keywords"));
    }

    /**
     * Categories (name and save path) and tags, as lists with a form under each. Not settings
     * keys: the lists live in {@code categories.json} and {@code tags.json}, through the store,
     * and the window re-files the torrents when one is deleted.
     */
    @Initializer // build() makes every page
    private void buildLabels(VBox page) {
        VBox categories = section(page, tr("settings.labels.categories"));
        categoryTable = new TableView<>();
        Accessible.name(categoryTable, tr("settings.labels.categories"));
        categoryTable.setPrefHeight(170);
        categoryTable.setPlaceholder(new Label(tr("settings.labels.categories.empty")));
        categoryTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<com.torrenta.engine.Category, String> name = new TableColumn<>(tr("common.name"));
        name.setPrefWidth(160);
        name.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().name()));
        TableColumn<com.torrenta.engine.Category, String> path = new TableColumn<>(tr("settings.labels.savePath"));
        path.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().savePath().isEmpty()
                        ? tr("settings.labels.downloadFolder")
                        : c.getValue().savePath()));
        categoryTable.getColumns().addAll(List.of(name, path));
        categoryName = new TextField();
        categoryName.setPromptText(tr("settings.labels.categoryName.prompt"));
        categoryName.setPrefColumnCount(12);
        categoryPath = new TextField();
        categoryPath.setPromptText(tr("settings.labels.categoryPath.prompt"));
        HBox.setHgrow(categoryPath, Priority.ALWAYS);
        Button browse = new Button(tr("common.browse"));
        browse.setOnAction(e -> {
            FolderChooser.pick(
                    stage,
                    tr("settings.labels.categoryPath.chooser"),
                    categoryPath.getText(),
                    chosen -> categoryPath.setText(chosen.getAbsolutePath()));
        });
        Button save = new Button(tr("common.save"));
        save.setDefaultButton(false);
        save.disableProperty().bind(categoryName.textProperty().map(String::isBlank));
        save.setOnAction(e -> saveCategory());
        categoryName.setOnAction(e -> saveCategory());
        categoryPath.setOnAction(e -> saveCategory());
        categoryDelete = new Button(tr("common.remove"));
        categoryDelete
                .disableProperty()
                .bind(categoryTable.getSelectionModel().selectedItemProperty().isNull());
        categoryDelete.setOnAction(e -> deleteCategory());
        categoryTable.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (now == null) return;
            categoryName.setText(now.name());
            categoryPath.setText(now.savePath());
        });
        HBox form = new HBox(6, categoryName, categoryPath, browse, save, categoryDelete);
        form.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(tr("settings.labels.categories.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-row-description");
        VBox categoryBox = new VBox(8, hint, categoryTable, form);
        categories.getChildren().add(categoryBox);
        rows.add(new Row(
                Category.LABELS,
                categoryBox,
                tr("settings.labels.categories") + " | " + tr("settings.labels.categories.keywords"),
                categories));

        VBox tags = section(page, tr("settings.labels.tags"));
        tagList = new ListView<>();
        Accessible.name(tagList, tr("settings.labels.tags"));
        tagList.setPrefHeight(130);
        tagList.setPlaceholder(new Label(tr("settings.labels.tags.empty")));
        newTag = new TextField();
        newTag.setPromptText(tr("settings.labels.newTag.prompt"));
        HBox.setHgrow(newTag, Priority.ALWAYS);
        Button addTag = new Button(tr("common.add"));
        addTag.disableProperty().bind(newTag.textProperty().map(String::isBlank));
        addTag.setOnAction(e -> addTags());
        newTag.setOnAction(e -> addTags());
        tagDelete = new Button(tr("common.remove"));
        tagDelete
                .disableProperty()
                .bind(tagList.getSelectionModel().selectedItemProperty().isNull());
        tagDelete.setOnAction(e -> deleteTag());
        HBox tagForm = new HBox(6, newTag, addTag, tagDelete);
        tagForm.setAlignment(Pos.CENTER_LEFT);
        Label tagHint = new Label(tr("settings.labels.tags.hint"));
        tagHint.setWrapText(true);
        tagHint.getStyleClass().add("settings-row-description");
        VBox tagBox = new VBox(8, tagHint, tagList, tagForm);
        tags.getChildren().add(tagBox);
        rows.add(new Row(
                Category.LABELS,
                tagBox,
                tr("settings.labels.tags") + " | " + tr("settings.labels.tags.keywords"),
                tags));
    }

    private void saveCategory() {
        if (labelStore == null || categoryName.getText().isBlank()) return;
        try {
            labelStore.putCategory(new com.torrenta.engine.Category(categoryName.getText(), categoryPath.getText()));
        } catch (IOException | IllegalArgumentException e) {
            report(tr("settings.labels.saveCategoryFailed", e.getMessage()));
            return;
        }
        String saved = categoryName.getText().trim();
        reloadLabels();
        categoryTable.getItems().stream()
                .filter(c -> c.name().equals(saved))
                .findFirst()
                .ifPresent(c -> categoryTable.getSelectionModel().select(c));
        labelsHost.labelsChanged();
    }

    private void deleteCategory() {
        com.torrenta.engine.Category selected =
                categoryTable.getSelectionModel().getSelectedItem();
        if (labelStore == null || selected == null) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.CATEGORY, selected.name())) return;
        try {
            labelStore.removeCategory(selected.name());
        } catch (IOException e) {
            report(tr("settings.labels.deleteCategoryFailed", e.getMessage()));
            return;
        }
        categoryName.clear();
        categoryPath.clear();
        reloadLabels();
        labelsHost.categoryDeleted(selected.name());
    }

    private void addTags() {
        if (labelStore == null || newTag.getText().isBlank()) return;
        try {
            labelStore.addTags(List.of(newTag.getText()));
        } catch (IOException e) {
            report(tr("settings.labels.saveTagsFailed", e.getMessage()));
            return;
        }
        newTag.clear();
        reloadLabels();
        labelsHost.labelsChanged();
    }

    private void deleteTag() {
        String selected = tagList.getSelectionModel().getSelectedItem();
        if (labelStore == null || selected == null) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.TAG, selected)) return;
        try {
            labelStore.removeTag(selected);
        } catch (IOException e) {
            report(tr("settings.labels.deleteTagFailed", e.getMessage()));
            return;
        }
        reloadLabels();
        labelsHost.tagDeleted(selected);
    }

    /** The store's lists into the two controls; keeps the category selection where it can. */
    void reloadLabels() {
        if (labelStore == null || categoryTable == null) return;
        com.torrenta.engine.Category selected =
                categoryTable.getSelectionModel().getSelectedItem();
        categoryTable.getItems().setAll(labelStore.categories());
        if (selected != null) {
            categoryTable.getItems().stream()
                    .filter(c -> c.name().equals(selected.name()))
                    .findFirst()
                    .ifPresent(c -> categoryTable.getSelectionModel().select(c));
        }
        tagList.getItems().setAll(labelStore.tags());
    }

    /** A failed write has nowhere to go but a dialog here: the window's status bar is not ours. */
    private void report(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING, message);
        alert.setTitle(tr("settings.title", AppInfo.NAME));
        alert.setHeaderText(null);
        StockButtons.translate(alert);
        alert.initOwner(stage);
        DialogPanes.styled(alert.getDialogPane());
        alert.showAndWait();
    }

    @Initializer // build() makes every page
    private void buildWatch(VBox page) {
        VBox folders = section(page, tr("settings.watchFolders.folders"));
        watchTable = new TableView<>();
        Accessible.name(watchTable, tr("settings.watchFolders.folders"));
        watchTable.setPrefHeight(190);
        watchTable.setPlaceholder(new Label(tr("settings.watchFolders.empty")));
        watchTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<WatchFolder, String> folder = new TableColumn<>(tr("settings.watchFolders.column.folder"));
        folder.setPrefWidth(200);
        folder.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().folder()));
        TableColumn<WatchFolder, String> saveTo = new TableColumn<>(tr("settings.watchFolders.column.saveTo"));
        saveTo.setPrefWidth(170);
        saveTo.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                switch (c.getValue().saveTo()) {
                    case DEFAULT -> tr("settings.watchFolders.saveTo.downloadFolder");
                    case WATCH_FOLDER -> tr("settings.watchFolders.saveTo.watchFolder");
                    case FOLDER -> c.getValue().savePath();
                }));
        TableColumn<WatchFolder, String> after = new TableColumn<>(tr("settings.watchFolders.column.afterAdding"));
        after.setPrefWidth(110);
        after.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                switch (c.getValue().afterAdd()) {
                    case DELETE -> tr("common.delete");
                    case RENAME -> tr("settings.watchFolders.afterAdd.rename");
                }));
        TableColumn<WatchFolder, String> category = new TableColumn<>(tr("settings.watchFolders.column.category"));
        category.setPrefWidth(100);
        category.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().category().isEmpty() ? "" : c.getValue().category()));
        TableColumn<WatchFolder, String> paused = new TableColumn<>(tr("settings.watchFolders.column.paused"));
        paused.setPrefWidth(60);
        paused.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().startPaused() ? tr("settings.table.yes") : ""));
        watchTable.getColumns().addAll(List.of(folder, saveTo, after, category, paused));
        watchTable.setRowFactory(t -> {
            javafx.scene.control.TableRow<WatchFolder> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) editWatchFolder();
            });
            return row;
        });
        Button add = new Button(tr("settings.table.add"));
        add.setOnAction(e -> addWatchFolder());
        Button edit = new Button(tr("common.edit"));
        edit.disableProperty()
                .bind(watchTable.getSelectionModel().selectedItemProperty().isNull());
        edit.setOnAction(e -> editWatchFolder());
        Button remove = new Button(tr("common.remove"));
        remove.disableProperty()
                .bind(watchTable.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> removeWatchFolder());
        HBox buttons = new HBox(6, add, edit, remove);
        buttons.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(tr("settings.watchFolders.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-row-description");
        watchStatusLabel = new Label();
        watchStatusLabel.setWrapText(true);
        watchStatusLabel.getStyleClass().add("settings-row-description");
        VBox box = new VBox(8, hint, watchTable, buttons, watchStatusLabel);
        folders.getChildren().add(box);
        rows.add(new Row(
                Category.WATCH,
                box,
                tr("settings.watchFolders.title") + " | " + tr("settings.watchFolders.keywords"),
                folders));
    }

    private void addWatchFolder() {
        if (watchStore == null) return;
        watchDialog = new WatchFolderDialog(stage, null, labelStore == null ? List.of() : labelStore.categories());
        Optional<WatchFolder> made = watchDialog.showAndWait();
        watchDialog = null;
        if (made.isEmpty()) return;
        List<WatchFolder> list = new ArrayList<>(watchStore.entries());
        list.add(made.get());
        saveWatchFolders(list, made.get());
    }

    private void editWatchFolder() {
        WatchFolder selected = watchTable.getSelectionModel().getSelectedItem();
        if (watchStore == null || selected == null) return;
        watchDialog = new WatchFolderDialog(stage, selected, labelStore == null ? List.of() : labelStore.categories());
        Optional<WatchFolder> edited = watchDialog.showAndWait();
        watchDialog = null;
        if (edited.isEmpty()) return;
        List<WatchFolder> list = new ArrayList<>(watchStore.entries());
        int at = list.indexOf(selected);
        if (at < 0) list.add(edited.get());
        else list.set(at, edited.get());
        saveWatchFolders(list, edited.get());
    }

    private void removeWatchFolder() {
        WatchFolder selected = watchTable.getSelectionModel().getSelectedItem();
        if (watchStore == null || selected == null) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.WATCH_FOLDER, selected.folder())) return;
        List<WatchFolder> list = new ArrayList<>(watchStore.entries());
        list.remove(selected);
        saveWatchFolders(list, null);
    }

    private void saveWatchFolders(List<WatchFolder> list, @Nullable WatchFolder select) {
        WatchFolderStore watchStore = this.watchStore;
        if (watchStore == null) return;
        try {
            watchStore.set(list);
        } catch (IOException e) {
            report(tr("settings.watchFolders.saveFailed", e.getMessage()));
            return;
        }
        reloadWatch();
        if (select != null) watchTable.getSelectionModel().select(select);
        watchHost.watchFoldersChanged();
        refreshWatchStatus();
    }

    /** The store's list into the table; keeps the selection where it can. */
    private void reloadWatch() {
        if (watchStore == null || watchTable == null) return;
        WatchFolder selected = watchTable.getSelectionModel().getSelectedItem();
        watchTable.getItems().setAll(watchStore.entries());
        if (selected != null && watchTable.getItems().contains(selected))
            watchTable.getSelectionModel().select(selected);
        refreshWatchStatus();
    }

    @Initializer // build() makes every page
    private void buildRss(VBox page) {
        VBox refresh = section(page, tr("settings.rss.refreshing"));
        rssMinutes = new Spinner<>(Feed.MIN_MINUTES, Feed.MAX_MINUTES, 30, 5);
        rssMinutes.setEditable(true);
        Spinners.commitOnBlur(rssMinutes);
        rssMinutes.setPrefWidth(90);
        rssMinutes.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setRssRefreshMinutes(now);
            savedHere();
        });
        row(
                Category.RSS,
                refresh,
                tr("settings.rss.refreshMinutes"),
                tr("settings.rss.refreshMinutes.desc"),
                rssMinutes,
                tr("settings.rss.refreshMinutes.keywords"));
        rssAutoDownload = new SettingSwitch();
        rssAutoDownload.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setRssAutoDownload(now);
            savedHere();
            reloadRules();
        });
        row(
                Category.RSS,
                refresh,
                tr("settings.rss.autoDownload"),
                tr("settings.rss.autoDownload.desc"),
                rssAutoDownload,
                tr("settings.rss.autoDownload.keywords"));

        VBox feeds = section(page, tr("settings.rss.feeds"));
        rssTable = new TableView<>();
        Accessible.name(rssTable, tr("settings.rss.feeds"));
        rssTable.setPrefHeight(190);
        rssTable.setPlaceholder(new Label(tr("settings.rss.feeds.empty")));
        rssTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<Feed, String> name = new TableColumn<>(tr("common.name"));
        name.setPrefWidth(130);
        name.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().displayName()));
        TableColumn<Feed, String> url = new TableColumn<>(tr("settings.rss.column.url"));
        url.setPrefWidth(190);
        url.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().url()));
        TableColumn<Feed, String> last = new TableColumn<>(tr("settings.rss.column.lastRefresh"));
        last.setPrefWidth(110);
        last.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(rssLastRefresh(c.getValue())));
        TableColumn<Feed, String> unread = new TableColumn<>(tr("settings.rss.column.unread"));
        unread.setPrefWidth(70);
        unread.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                rssService == null
                        ? ""
                        : Integer.toString(rssService.unread(c.getValue().id()))));
        TableColumn<Feed, String> status = new TableColumn<>(tr("settings.rss.column.status"));
        status.setPrefWidth(140);
        status.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(rssFeedStatus(c.getValue())));
        rssTable.getColumns().addAll(List.of(name, url, last, unread, status));
        rssTable.setRowFactory(t -> {
            javafx.scene.control.TableRow<Feed> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) editRssFeed();
            });
            return row;
        });
        Button add = new Button(tr("settings.table.add"));
        add.setOnAction(e -> addRssFeed(""));
        Button edit = new Button(tr("common.edit"));
        edit.disableProperty()
                .bind(rssTable.getSelectionModel().selectedItemProperty().isNull());
        edit.setOnAction(e -> editRssFeed());
        Button remove = new Button(tr("common.remove"));
        remove.disableProperty()
                .bind(rssTable.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> removeRssFeed());
        Button refreshNow = new Button(tr("settings.rss.refresh"));
        refreshNow.setOnAction(e -> refreshFeedsNow());
        HBox buttons = new HBox(6, add, edit, remove, refreshNow);
        buttons.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(tr("settings.rss.feeds.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-row-description");
        rssStatusLabel = new Label();
        rssStatusLabel.setWrapText(true);
        rssStatusLabel.getStyleClass().add("settings-row-description");
        VBox box = new VBox(8, hint, rssTable, buttons, rssStatusLabel);
        feeds.getChildren().add(box);
        rows.add(new Row(
                Category.RSS, box, tr("settings.rss.feeds") + " | " + tr("settings.rss.feeds.keywords"), feeds));

        VBox rulesSection = section(page, tr("settings.rss.rules"));
        rulesTable = new TableView<>();
        Accessible.name(rulesTable, tr("settings.rss.rules"));
        rulesTable.setPrefHeight(170);
        rulesTable.setPlaceholder(new Label(tr("settings.rss.rules.empty")));
        rulesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<Rule, String> ruleName = new TableColumn<>(tr("common.name"));
        ruleName.setPrefWidth(160);
        ruleName.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().name()));
        TableColumn<Rule, String> ruleOn = new TableColumn<>(tr("common.enabled"));
        ruleOn.setPrefWidth(70);
        ruleOn.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().enabled() ? tr("settings.table.yes") : tr("settings.table.no")));
        TableColumn<Rule, String> ruleFeeds = new TableColumn<>(tr("settings.rss.feeds"));
        ruleFeeds.setPrefWidth(200);
        ruleFeeds.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                rssService == null ? "" : RuleText.feedsText(c.getValue(), rssService.namesById())));
        TableColumn<Rule, String> ruleLast = new TableColumn<>(tr("settings.rss.column.lastMatch"));
        ruleLast.setPrefWidth(110);
        ruleLast.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                RuleText.lastMatchText(c.getValue(), System.currentTimeMillis())));
        rulesTable.getColumns().addAll(List.of(ruleName, ruleOn, ruleFeeds, ruleLast));
        rulesTable.setRowFactory(t -> {
            javafx.scene.control.TableRow<Rule> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) editRule();
            });
            return row;
        });
        Button addRule = new Button(tr("settings.table.add"));
        addRule.setOnAction(e -> addRule("", ""));
        Button editRule = new Button(tr("common.edit"));
        editRule.disableProperty()
                .bind(rulesTable.getSelectionModel().selectedItemProperty().isNull());
        editRule.setOnAction(e -> editRule());
        Button removeRule = new Button(tr("common.remove"));
        removeRule
                .disableProperty()
                .bind(rulesTable.getSelectionModel().selectedItemProperty().isNull());
        removeRule.setOnAction(e -> removeRule());
        Button duplicateRule = new Button(tr("settings.rss.duplicate"));
        duplicateRule
                .disableProperty()
                .bind(rulesTable.getSelectionModel().selectedItemProperty().isNull());
        duplicateRule.setOnAction(e -> duplicateRule());
        Button runRules = new Button(tr("settings.rss.runRules"));
        runRules.setOnAction(e -> {
            if (rssService != null) rssService.runRulesNow();
        });
        HBox ruleButtons = new HBox(6, addRule, editRule, removeRule, duplicateRule, runRules);
        ruleButtons.setAlignment(Pos.CENTER_LEFT);
        Label rulesHint = new Label(tr("settings.rss.rules.hint"));
        rulesHint.setWrapText(true);
        rulesHint.getStyleClass().add("settings-row-description");
        rulesStatusLabel = new Label();
        rulesStatusLabel.setWrapText(true);
        rulesStatusLabel.getStyleClass().add("settings-row-description");
        VBox rulesBox = new VBox(8, rulesHint, rulesTable, ruleButtons, rulesStatusLabel);
        rulesSection.getChildren().add(rulesBox);
        rows.add(new Row(
                Category.RSS,
                rulesBox,
                tr("settings.rss.rules") + " | " + tr("settings.rss.rules.keywords"),
                rulesSection));
    }

    private void addRule(String name, String mustContain) {
        if (rssService == null || (ruleDialog != null && ruleDialog.isShowing())) return;
        Set<String> taken = new LinkedHashSet<>();
        for (Rule r : rssService.rules()) taken.add(r.name());
        ruleDialog = new RuleDialog(stage, null, rssService.feeds(), categoriesForRules(), taken, ruleArticles());
        if (!name.isEmpty() || !mustContain.isEmpty()) ruleDialog.prefill(RuleText.freshName(name, taken), mustContain);
        Optional<Rule> made = ruleDialog.showAndWait();
        ruleDialog = null;
        if (made.isEmpty()) return;
        saveRule(null, made.get());
    }

    private void editRule() {
        Rule selected = rulesTable.getSelectionModel().getSelectedItem();
        if (rssService == null || selected == null || (ruleDialog != null && ruleDialog.isShowing())) return;
        Set<String> taken = new LinkedHashSet<>();
        for (Rule r : rssService.rules()) if (!r.name().equals(selected.name())) taken.add(r.name());
        ruleDialog = new RuleDialog(stage, selected, rssService.feeds(), categoriesForRules(), taken, ruleArticles());
        Optional<Rule> edited = ruleDialog.showAndWait();
        ruleDialog = null;
        if (edited.isEmpty()) return;
        saveRule(selected.name(), edited.get());
    }

    private void duplicateRule() {
        Rule selected = rulesTable.getSelectionModel().getSelectedItem();
        if (rssService == null || selected == null) return;
        Set<String> taken = new LinkedHashSet<>();
        for (Rule r : rssService.rules()) taken.add(r.name());
        saveRule(null, selected.duplicate(RuleText.copyName(selected.name(), taken)));
    }

    private void removeRule() {
        Rule selected = rulesTable.getSelectionModel().getSelectedItem();
        if (rssService == null || selected == null) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.RULE, selected.name())) return;
        try {
            rssService.removeRule(selected.name());
        } catch (IOException e) {
            report(tr("settings.rss.removeRuleFailed", e.getMessage()));
        }
        reloadRules();
    }

    private void saveRule(@Nullable String replacing, Rule rule) {
        RssService rssService = this.rssService;
        if (rssService == null) return;
        try {
            rssService.putRule(replacing, rule);
        } catch (IOException e) {
            report(tr("settings.rss.saveRuleFailed", e.getMessage()));
            return;
        } catch (IllegalArgumentException e) {
            report(String.valueOf(e.getMessage()));
            return;
        }
        reloadRules();
        for (Rule r : rulesTable.getItems())
            if (r.name().equals(rule.name())) rulesTable.getSelectionModel().select(r);
    }

    private List<com.torrenta.engine.Category> categoriesForRules() {
        return labelStore == null ? List.of() : labelStore.categories();
    }

    private RuleDialog.Articles ruleArticles() {
        return new RuleDialog.Articles() {
            @Override
            public List<com.torrenta.rss.Article> all() {
                RssService service = rssService;
                return service == null ? List.of() : service.allArticles();
            }

            @Override
            public Map<String, String> namesById() {
                RssService service = rssService;
                return service == null ? Map.of() : service.namesById();
            }
        };
    }

    /** The service's rules into the table; keeps the selection where it can. */
    private void reloadRules() {
        if (rssService == null || rulesTable == null) return;
        Rule selected = rulesTable.getSelectionModel().getSelectedItem();
        List<Rule> rules = rssService.rules();
        rulesTable.getItems().setAll(rules);
        if (selected != null) {
            for (Rule r : rules)
                if (r.name().equals(selected.name()))
                    rulesTable.getSelectionModel().select(r);
        }
        rulesStatusLabel.setText(RuleText.rulesStatus(rules, settings.rssAutoDownload()));
    }

    private String rssLastRefresh(Feed feed) {
        if (rssService == null) return "";
        RssService.Status s = rssService.status(feed.id());
        return s.refreshing()
                ? tr("settings.rss.feedRefreshing")
                : s.refreshedEpochMs() <= 0
                        ? tr("settings.rss.never")
                        : RssText.ago(s.refreshedEpochMs(), System.currentTimeMillis());
    }

    private String rssFeedStatus(Feed feed) {
        if (rssService == null) return "";
        RssService.Status s = rssService.status(feed.id());
        return s.failed()
                ? tr("settings.rss.lastError", s.error())
                : s.refreshedEpochMs() <= 0 ? "" : tr("settings.rss.ok");
    }

    private void addRssFeed(String prefill) {
        if (rssService == null || (rssDialog != null && rssDialog.isShowing())) return;
        rssDialog = new FeedDialog(stage, null, rssService.source(), settings.rssRefreshMinutes());
        if (!prefill.isEmpty()) rssDialog.prefillUrl(prefill);
        Optional<Feed> made = rssDialog.showAndWait();
        rssDialog = null;
        if (made.isEmpty()) return;
        try {
            rssService.addFeed(made.get());
        } catch (IOException e) {
            report(tr("settings.rss.saveFeedFailed", e.getMessage()));
            return;
        }
        reloadRss();
        rssTable.getSelectionModel().select(made.get());
    }

    private void editRssFeed() {
        Feed selected = rssTable.getSelectionModel().getSelectedItem();
        if (rssService == null || selected == null) return;
        rssDialog = new FeedDialog(stage, selected, rssService.source(), settings.rssRefreshMinutes());
        Optional<Feed> edited = rssDialog.showAndWait();
        rssDialog = null;
        if (edited.isEmpty()) return;
        try {
            rssService.updateFeed(edited.get());
        } catch (IOException e) {
            report(tr("settings.rss.saveFeedFailed", e.getMessage()));
            return;
        }
        reloadRss();
        rssTable.getSelectionModel().select(edited.get());
    }

    private void removeRssFeed() {
        Feed selected = rssTable.getSelectionModel().getSelectedItem();
        if (rssService == null || selected == null) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.FEED, selected.displayName())) return;
        try {
            rssService.removeFeed(selected.id());
        } catch (IOException e) {
            report(tr("settings.rss.removeFeedFailed", e.getMessage()));
        }
        reloadRss();
    }

    /** The service's list into the table; keeps the selection where it can. */
    private void reloadRss() {
        if (rssService == null || rssTable == null) return;
        // Every feed refresh and every article read fires this; a hidden window reloads on show.
        if (!stage.isShowing()) {
            rssReloadOwed = true;
            return;
        }
        rssReloadOwed = false;
        Feed selected = rssTable.getSelectionModel().getSelectedItem();
        List<Feed> feeds = rssService.feeds();
        rssTable.getItems().setAll(feeds);
        if (selected != null) {
            for (Feed f : feeds)
                if (f.id().equals(selected.id())) rssTable.getSelectionModel().select(f);
        }
        reloadRules();
        int unread = rssService.unreadTotal();
        rssStatusLabel.setText(feeds.isEmpty() ? "" : tr("settings.rss.status", feeds.size(), unread));
    }

    @Initializer // build() makes every page
    private void buildSearch(VBox page) {
        VBox providers = section(page, tr("settings.search.providers"));
        searchTable = new TableView<>();
        Accessible.name(searchTable, tr("settings.search.providers"));
        searchTable.setPrefHeight(190);
        searchTable.setPlaceholder(new Label(tr("settings.search.providers.empty")));
        searchTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<TorznabEndpoint, String> name = new TableColumn<>(tr("common.name"));
        name.setPrefWidth(120);
        name.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().name()));
        TableColumn<TorznabEndpoint, String> url = new TableColumn<>(tr("settings.search.column.url"));
        url.setPrefWidth(260);
        url.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().url()));
        TableColumn<TorznabEndpoint, String> key = new TableColumn<>(tr("settings.search.column.apiKey"));
        key.setPrefWidth(100); // "needed here" on a server whose key is on another machine
        key.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().maskedKey()));
        TableColumn<TorznabEndpoint, String> enabled = new TableColumn<>(tr("common.enabled"));
        enabled.setPrefWidth(60);
        enabled.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().enabled() ? tr("settings.table.yes") : ""));
        TableColumn<TorznabEndpoint, String> categories = new TableColumn<>(tr("settings.search.column.categories"));
        categories.setPrefWidth(90);
        categories.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().categories() < 0
                        ? tr("settings.search.notTested")
                        : Integer.toString(c.getValue().categories())));
        searchTable.getColumns().addAll(List.of(name, url, key, enabled, categories));
        searchTable.setRowFactory(t -> {
            javafx.scene.control.TableRow<TorznabEndpoint> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) editSearchProvider();
            });
            return row;
        });
        Button add = new Button(tr("settings.table.add"));
        add.setOnAction(e -> addSearchProvider());
        Button edit = new Button(tr("common.edit"));
        edit.disableProperty()
                .bind(searchTable.getSelectionModel().selectedItemProperty().isNull());
        edit.setOnAction(e -> editSearchProvider());
        Button remove = new Button(tr("common.remove"));
        remove.disableProperty()
                .bind(searchTable.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> removeSearchProvider());
        Button test = new Button(tr("settings.search.test"));
        test.disableProperty()
                .bind(searchTable.getSelectionModel().selectedItemProperty().isNull());
        test.setOnAction(e -> testSearchProvider());
        HBox buttons = new HBox(6, add, edit, remove, test);
        buttons.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(tr("settings.search.providers.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-row-description");
        searchStatusLabel = new Label();
        searchStatusLabel.setWrapText(true);
        searchStatusLabel.getStyleClass().add("settings-row-description");
        VBox box = new VBox(8, hint, searchTable, buttons, searchStatusLabel);
        providers.getChildren().add(box);
        rows.add(new Row(
                Category.SEARCH,
                box,
                tr("settings.search.providers") + " | " + tr("settings.search.providers.keywords"),
                providers));
        buildDefinitions(page);
    }

    /** The definition files: listed read-only, switched on or off, reloaded, the folder opened. */
    @Initializer // build() makes every page
    private void buildDefinitions(VBox page) {
        VBox section = section(page, tr("settings.search.definitions"));
        definitionTable = new TableView<>();
        Accessible.name(definitionTable, tr("settings.search.definitions"));
        definitionTable.setPrefHeight(160);
        definitionTable.setPlaceholder(new Label(tr("settings.search.definitions.empty")));
        definitionTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<DefinitionStore.Entry, String> name = new TableColumn<>(tr("common.name"));
        name.setPrefWidth(140);
        name.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().name()));
        TableColumn<DefinitionStore.Entry, String> file = new TableColumn<>(tr("settings.search.column.file"));
        file.setPrefWidth(150);
        file.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().file().getFileName().toString()));
        TableColumn<DefinitionStore.Entry, String> type = new TableColumn<>(tr("settings.search.column.type"));
        type.setPrefWidth(50);
        type.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(definitionType(c.getValue())));
        TableColumn<DefinitionStore.Entry, String> on = new TableColumn<>(tr("common.enabled"));
        on.setPrefWidth(60);
        on.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                !c.getValue().loaded()
                        ? ""
                        : settings.disabledSearchDefinitions()
                                        .contains(c.getValue().id())
                                ? ""
                                : tr("settings.table.yes")));
        TableColumn<DefinitionStore.Entry, String> status = new TableColumn<>(tr("settings.search.column.status"));
        status.setPrefWidth(220);
        status.setCellValueFactory(
                c -> new javafx.beans.property.ReadOnlyStringWrapper(definitionStatus(c.getValue())));
        definitionTable.getColumns().addAll(List.of(name, file, type, on, status));
        definitionTable.setRowFactory(t -> {
            javafx.scene.control.TableRow<DefinitionStore.Entry> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) toggleDefinition();
            });
            return row;
        });
        definitionTable.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.SPACE) {
                toggleDefinition();
                e.consume();
            }
        });
        Button toggle = new Button(tr("settings.search.toggle"));
        toggle.disableProperty()
                .bind(definitionTable.getSelectionModel().selectedItemProperty().isNull());
        toggle.setOnAction(e -> toggleDefinition());
        Button reload = new Button(tr("settings.search.reload"));
        reload.setOnAction(e -> reloadDefinitionsPressed());
        Button open = new Button(tr("settings.search.openFolder"));
        open.setOnAction(e -> openDefinitionFolder.run());
        Button export = new Button(tr("settings.search.export"));
        export.disableProperty().bind(Bindings.isEmpty(definitionTable.getItems()));
        export.setOnAction(e -> exportDefinitionsPressed());
        HBox buttons = new HBox(6, toggle, reload, open, export);
        buttons.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(tr("settings.search.definitions.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-row-description");
        definitionStatusLabel = new Label();
        definitionStatusLabel.setWrapText(true);
        definitionStatusLabel.getStyleClass().add("settings-row-description");
        VBox box = new VBox(8, hint, definitionTable, buttons, definitionStatusLabel);
        section.getChildren().add(box);
        rows.add(new Row(
                Category.SEARCH,
                box,
                tr("settings.search.definitions") + " | " + tr("settings.search.definitions.keywords"),
                section));
    }

    private static String definitionType(DefinitionStore.Entry e) {
        com.torrenta.search.Definition d = e.definition();
        return d != null ? d.type().name().toLowerCase(Locale.ROOT) : "";
    }

    private static String definitionStatus(DefinitionStore.Entry e) {
        if (e.loaded()) return tr("settings.search.loaded");
        String problem = e.problem();
        String prefix = e.file().getFileName() + ": ";
        return problem.startsWith(prefix) ? problem.substring(prefix.length()) : problem;
    }

    private void toggleDefinition() {
        DefinitionStore.Entry selected = definitionTable.getSelectionModel().getSelectedItem();
        if (selected == null || !selected.loaded()) return;
        Set<String> off = new LinkedHashSet<>(settings.disabledSearchDefinitions());
        if (!off.remove(selected.id())) off.add(selected.id());
        settings.setDisabledSearchDefinitions(off);
        savedHere();
        reloadDefinitions();
        definitionTable.getSelectionModel().select(selected);
        onSearchProvidersChanged.run();
    }

    /** Asks where, then writes every definition file into one zip. */
    private void exportDefinitionsPressed() {
        if (definitionStore == null) return;
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(tr("settings.search.export.title"));
        chooser.getExtensionFilters()
                .add(new javafx.stage.FileChooser.ExtensionFilter(tr("settings.search.export.filter"), "*.zip"));
        chooser.setInitialFileName(DefinitionStore.exportName(java.time.LocalDate.now()));
        File chosen = chooser.showSaveDialog(stage);
        if (chosen != null) exportDefinitions(DefinitionStore.withZipSuffix(chosen.toPath()));
    }

    /** Writes the zip and says so on the page's status line; the capture's way past the chooser. */
    void exportDefinitions(Path target) {
        DefinitionStore store = definitionStore;
        Label line = definitionStatusLabel;
        if (store == null || line == null) return;
        // Written on a virtual thread (PERF-01); the page says how it went.
        OffFx.run("definitions-export", () -> {
            String said;
            try {
                said = tr("settings.search.export.done", store.exportZip(target), target);
            } catch (IOException e) {
                said = tr("settings.search.export.failed", target, e.getMessage());
            }
            String text = said;
            OffFx.back(() -> line.setText(text));
        });
    }

    /** The definitions' status line, for a capture. */
    String definitionStatusForCapture() {
        return definitionStatusLabel == null ? "" : definitionStatusLabel.getText();
    }

    private void reloadDefinitionsPressed() {
        DefinitionStore store = definitionStore;
        if (store == null) return;
        // The files read on a virtual thread (PERF-01), the table drawn again back on this one.
        OffFx.run("definitions-reload", () -> {
            store.load();
            OffFx.back(() -> {
                reloadDefinitions();
                onSearchProvidersChanged.run();
            });
        });
    }

    /** The store's entries into the table; keeps the selection where it can. */
    private void reloadDefinitions() {
        if (definitionStore == null || definitionTable == null) return;
        DefinitionStore.Entry selected = definitionTable.getSelectionModel().getSelectedItem();
        List<DefinitionStore.Entry> entries = definitionStore.entries();
        definitionTable.getItems().setAll(entries);
        if (selected != null) {
            for (DefinitionStore.Entry e : entries) {
                if (e.file().equals(selected.file()))
                    definitionTable.getSelectionModel().select(e);
            }
        }
        definitionTable.refresh();
        if (definitionStatusLabel != null) {
            Set<String> off = settings.disabledSearchDefinitions();
            long loaded = entries.stream().filter(DefinitionStore.Entry::loaded).count();
            long on = entries.stream()
                    .filter(e -> e.loaded() && !off.contains(e.id()))
                    .count();
            long broken = entries.size() - loaded;
            definitionStatusLabel.setText(
                    entries.isEmpty()
                            ? tr("settings.search.definitions.folder", definitionStore.dir())
                            : tr("settings.search.definitions.status", on, loaded, broken, definitionStore.dir()));
        }
    }

    private void addSearchProvider() {
        if (searchStore == null) return;
        searchDialog = new SearchProviderDialog(stage, null, searchTester)
                .keptForSessionOnly(settings.secretsForSessionOnly());
        Optional<TorznabEndpoint> made = searchDialog.showAndWait();
        searchDialog = null;
        made.ifPresent(this::addSearchProvider);
    }

    private void addSearchProvider(TorznabEndpoint made) {
        SearchProviderStore searchStore = this.searchStore;
        if (searchStore == null) return;
        List<TorznabEndpoint> list = new ArrayList<>(searchStore.entries());
        list.add(made);
        saveSearchProviders(list, made);
    }

    private void editSearchProvider() {
        TorznabEndpoint selected = searchTable.getSelectionModel().getSelectedItem();
        if (searchStore == null || selected == null) return;
        searchDialog = new SearchProviderDialog(stage, selected, searchTester)
                .keptForSessionOnly(settings.secretsForSessionOnly());
        Optional<TorznabEndpoint> edited = searchDialog.showAndWait();
        searchDialog = null;
        if (edited.isEmpty()) return;
        List<TorznabEndpoint> list = new ArrayList<>(searchStore.entries());
        int at = list.indexOf(selected);
        if (at < 0) list.add(edited.get());
        else list.set(at, edited.get());
        saveSearchProviders(list, edited.get());
    }

    private void removeSearchProvider() {
        TorznabEndpoint selected = searchTable.getSelectionModel().getSelectedItem();
        if (searchStore == null || selected == null) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.SEARCH_PROVIDER, selected.name())) return;
        List<TorznabEndpoint> list = new ArrayList<>(searchStore.entries());
        list.remove(selected);
        saveSearchProviders(list, null);
    }

    /** Asks the selected server for its capabilities, off the FX thread, and writes the count back. */
    private void testSearchProvider() {
        TorznabEndpoint selected = searchTable.getSelectionModel().getSelectedItem();
        if (searchStore == null || selected == null) return;
        searchStatusLabel.setText(tr("settings.search.testing", selected.name()));
        Thread.ofVirtual().name("torznab-test").start(() -> {
            String line;
            TorznabEndpoint tested = null;
            try {
                TorznabProvider.Capabilities caps = searchTester.test(selected);
                tested = selected.tested(caps.title(), caps.categories().size());
                String found = SearchProviderDialog.categoriesLine(
                        caps.title(), caps.categories().size());
                line = caps.title().equalsIgnoreCase(selected.name())
                        ? found
                        : tr("settings.search.testResult", selected.name(), found);
            } catch (SearchException e) {
                line = tr("settings.search.testResult", selected.name(), e.getMessage());
            } catch (RuntimeException e) {
                line = tr("settings.search.testFailed", selected.name(), e);
            }
            TorznabEndpoint found = tested;
            String text = line;
            javafx.application.Platform.runLater(() -> {
                searchStatusLabel.setText(text);
                SearchProviderStore store = searchStore;
                if (found == null || found.equals(selected) || store == null) return;
                List<TorznabEndpoint> list = new ArrayList<>(store.entries());
                int at = list.indexOf(selected);
                if (at < 0) return;
                list.set(at, found);
                saveSearchProviders(list, found);
                searchStatusLabel.setText(text);
            });
        });
    }

    private void saveSearchProviders(List<TorznabEndpoint> list, @Nullable TorznabEndpoint select) {
        SearchProviderStore searchStore = this.searchStore;
        if (searchStore == null) return;
        try {
            searchStore.set(list);
        } catch (IOException e) {
            report(tr("settings.search.saveFailed", e.getMessage()));
            return;
        }
        reloadSearch();
        if (select != null) searchTable.getSelectionModel().select(select);
        onSearchProvidersChanged.run();
    }

    /** FX thread: the Search page's two tables again, after a sync changed what they show. */
    void reloadSearchPage() {
        reloadSearch();
        reloadDefinitions();
    }

    /** The store's list into the table; keeps the selection where it can. */
    private void reloadSearch() {
        if (searchStore == null || searchTable == null) return;
        TorznabEndpoint selected = searchTable.getSelectionModel().getSelectedItem();
        searchTable.getItems().setAll(searchStore.entries());
        if (selected != null && searchTable.getItems().contains(selected))
            searchTable.getSelectionModel().select(selected);
        if (searchStatusLabel != null && searchStatusLabel.getText().isEmpty())
            searchStatusLabel.setText(
                    searchStore.entries().isEmpty()
                            ? ""
                            : tr(
                                    "settings.search.enabledCount",
                                    searchStore.enabled().size(),
                                    searchStore.entries().size()));
    }

    // ---------------------------------------------------------------- engine profiles

    /** What the Engine page tells the window, on the FX thread. */
    interface ProfilesHost {
        /** Switch to this profile now, in place. */
        void switchTo(EngineProfile profile);

        /** The profile whose engine is running. */
        EngineProfile inUse();

        /** The running engine's description, or empty while none is up. */
        String engineLine();
    }

    private @Nullable ProfileStore profileStore;
    private @Nullable ProfilesHost profilesHost;
    private TableView<EngineProfile> profileTable;
    private Label profileStatusLabel;
    private Label profileInUseLabel;
    private @Nullable EngineProfileDialog profileDialog;
    /** Asks a daemon who it is; swapped for a fake in a capture or a test. */
    private EngineProfileDialog.Tester profileTester = TransmissionEngine::probe;

    /** The store the Engine page edits, and who to tell. */
    void setProfiles(ProfileStore store, ProfilesHost host) {
        this.profileStore = store;
        this.profilesHost = host;
        reloadProfiles();
    }

    /** The window's engine changed: the "in use" line follows. */
    void refreshProfiles() {
        reloadProfiles();
    }

    @Initializer // build() makes every page
    private void buildEngine(VBox page) {
        VBox section = section(page, tr("settings.engine.profiles"));
        profileTable = new TableView<>();
        Accessible.name(profileTable, tr("settings.engine.profiles"));
        profileTable.setPrefHeight(170);
        profileTable.setPlaceholder(new Label(tr("settings.engine.profiles.empty")));
        profileTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<EngineProfile, String> name = new TableColumn<>(tr("common.name"));
        name.setPrefWidth(150);
        name.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().displayName()));
        TableColumn<EngineProfile, String> kind = new TableColumn<>(tr("settings.engine.column.kind"));
        kind.setPrefWidth(80);
        kind.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().kind().label()));
        TableColumn<EngineProfile, String> url = new TableColumn<>(tr("settings.engine.column.url"));
        url.setPrefWidth(260);
        url.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().url()));
        TableColumn<EngineProfile, String> user = new TableColumn<>(tr("settings.engine.column.username"));
        user.setPrefWidth(100);
        user.setCellValueFactory(c ->
                new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().username()));
        TableColumn<EngineProfile, String> next = new TableColumn<>(tr("settings.engine.column.nextStart"));
        next.setPrefWidth(90);
        next.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().id().equals(settings.engineProfile()) ? tr("settings.table.yes") : ""));
        profileTable.getColumns().addAll(List.of(name, kind, url, user, next));
        profileTable.setRowFactory(t -> {
            javafx.scene.control.TableRow<EngineProfile> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty() && !row.getItem().isLocal()) editProfile();
            });
            return row;
        });
        javafx.beans.binding.BooleanBinding remoteSelected = Bindings.createBooleanBinding(
                () -> {
                    EngineProfile p = profileTable.getSelectionModel().getSelectedItem();
                    return p != null && !p.isLocal();
                },
                profileTable.getSelectionModel().selectedItemProperty());
        Button add = new Button(tr("settings.table.add"));
        add.setOnAction(e -> addProfile());
        Button edit = new Button(tr("common.edit"));
        edit.disableProperty().bind(remoteSelected.not());
        edit.setOnAction(e -> editProfile());
        Button remove = new Button(tr("common.remove"));
        remove.disableProperty().bind(remoteSelected.not());
        remove.setOnAction(e -> removeProfile());
        Button test = new Button(tr("settings.engine.test"));
        test.disableProperty().bind(remoteSelected.not());
        test.setOnAction(e -> testProfile());
        Button useNext = new Button(tr("settings.engine.useNext"));
        useNext.disableProperty()
                .bind(profileTable.getSelectionModel().selectedItemProperty().isNull());
        useNext.setOnAction(e -> useProfileNext());
        Button switchNow = new Button(tr("settings.engine.switchNow"));
        switchNow
                .disableProperty()
                .bind(profileTable.getSelectionModel().selectedItemProperty().isNull());
        switchNow.setOnAction(e -> switchProfileNow());
        HBox buttons = new HBox(6, add, edit, remove, test, useNext, switchNow);
        buttons.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(tr("settings.engine.profiles.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-row-description");
        profileInUseLabel = new Label();
        profileInUseLabel.setWrapText(true);
        profileInUseLabel.getStyleClass().add("settings-row-title");
        profileStatusLabel = new Label();
        profileStatusLabel.setWrapText(true);
        profileStatusLabel.getStyleClass().add("settings-row-description");
        VBox box = new VBox(8, hint, profileInUseLabel, profileTable, buttons, profileStatusLabel);
        section.getChildren().add(box);
        rows.add(new Row(
                Category.ENGINE_PROFILES,
                box,
                tr("settings.engine.profiles") + " | " + tr("settings.engine.profiles.keywords"),
                section));
    }

    private void addProfile() {
        if (profileStore == null) return;
        profileDialog = new EngineProfileDialog(stage, null, profileTester)
                .keptForSessionOnly(settings.secretsForSessionOnly());
        Optional<EngineProfile> made = profileDialog.showAndWait();
        profileDialog = null;
        if (made.isEmpty()) return;
        List<EngineProfile> list = new ArrayList<>(profileStore.entries());
        list.add(made.get());
        saveProfiles(list, made.get());
    }

    private void editProfile() {
        EngineProfile selected = profileTable.getSelectionModel().getSelectedItem();
        if (profileStore == null || selected == null || selected.isLocal()) return;
        profileDialog = new EngineProfileDialog(stage, selected, profileTester)
                .keptForSessionOnly(settings.secretsForSessionOnly());
        Optional<EngineProfile> edited = profileDialog.showAndWait();
        profileDialog = null;
        if (edited.isEmpty()) return;
        List<EngineProfile> list = new ArrayList<>(profileStore.entries());
        int at = list.indexOf(selected);
        if (at < 0) list.add(edited.get());
        else list.set(at, edited.get());
        saveProfiles(list, edited.get());
    }

    private void removeProfile() {
        EngineProfile selected = profileTable.getSelectionModel().getSelectedItem();
        if (profileStore == null || selected == null || selected.isLocal()) return;
        if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.ENGINE_PROFILE, selected.displayName())) return;
        List<EngineProfile> list = new ArrayList<>(profileStore.entries());
        list.remove(selected);
        if (settings.engineProfile().equals(selected.id())) {
            settings.setEngineProfile(EngineProfile.LOCAL_ID);
            savedHere();
        }
        saveProfiles(list, null);
    }

    /** Asks the selected daemon who it is, off the FX thread, and says so under the table. */
    private void testProfile() {
        EngineProfile selected = profileTable.getSelectionModel().getSelectedItem();
        if (selected == null || selected.isLocal()) return;
        profileStatusLabel.setText(tr("settings.engine.testing", selected.displayName()));
        Thread.ofVirtual().name("profile-test").start(() -> {
            String line;
            try {
                TransmissionEngine.Daemon d = profileTester.test(selected);
                line = tr("settings.engine.testResult", selected.displayName(), EngineProfileDialog.daemonLine(d));
            } catch (com.torrenta.engine.EngineException e) {
                line = tr("settings.engine.testFailed", selected.displayName(), e.getMessage());
            } catch (RuntimeException e) {
                line = tr("settings.engine.testFailed", selected.displayName(), e.toString());
            }
            String text = line;
            javafx.application.Platform.runLater(() -> profileStatusLabel.setText(text));
        });
    }

    private void useProfileNext() {
        EngineProfile selected = profileTable.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        settings.setEngineProfile(selected.id());
        savedHere();
        reloadProfiles();
        profileTable.getSelectionModel().select(selected);
        profileStatusLabel.setText(tr("settings.engine.nextStart", selected.displayName()));
    }

    private void switchProfileNow() {
        EngineProfile selected = profileTable.getSelectionModel().getSelectedItem();
        if (selected == null || profilesHost == null) return;
        profilesHost.switchTo(selected);
        reloadProfiles();
    }

    private void saveProfiles(List<EngineProfile> list, @Nullable EngineProfile select) {
        ProfileStore profileStore = this.profileStore;
        if (profileStore == null) return;
        try {
            profileStore.set(list);
        } catch (IOException e) {
            report(tr("settings.engine.saveFailed", e.getMessage()));
            return;
        }
        reloadProfiles();
        if (select != null) profileTable.getSelectionModel().select(select);
    }

    /** The store's list into the table, the local engine first; the "in use" line refreshed. */
    private void reloadProfiles() {
        if (profileStore == null || profileTable == null) return;
        EngineProfile selected = profileTable.getSelectionModel().getSelectedItem();
        profileTable.getItems().setAll(profileStore.all());
        if (selected != null && profileTable.getItems().contains(selected))
            profileTable.getSelectionModel().select(selected);
        if (profilesHost != null) {
            EngineProfile inUse = profilesHost.inUse();
            String engine = profilesHost.engineLine();
            EngineProfile next = profileStore.byId(settings.engineProfile()).orElse(EngineProfile.LOCAL);
            profileInUseLabel.setText(tr(
                    "settings.engine.inUse",
                    inUse.displayName(),
                    engine.isEmpty() ? 0 : 1,
                    engine,
                    next.id().equals(inUse.id()) ? 0 : 1,
                    next.displayName()));
        }
    }

    /** The open profile dialog's test line, for a capture. */
    String profileDialogStatusForCapture() {
        return profileDialog != null && profileDialog.isShowing() ? profileDialog.statusText() : "";
    }

    /** Opens the Add Profile dialog on the next pulse, with the URL filled in and Test pressed when asked. */
    void openProfileDialogForCapture(String url, boolean test) {
        selectPageForCapture("ENGINE_PROFILES");
        javafx.application.Platform.runLater(() -> {
            if (profileStore == null) return;
            profileDialog = new EngineProfileDialog(stage, null, profileTester)
                    .keptForSessionOnly(settings.secretsForSessionOnly());
            profileDialog.prefillUrl(url);
            if (test) javafx.application.Platform.runLater(profileDialog::runTest);
            Optional<EngineProfile> made = profileDialog.showAndWait();
            profileDialog = null;
            if (made.isPresent()) {
                List<EngineProfile> list = new ArrayList<>(profileStore.entries());
                list.add(made.get());
                saveProfiles(list, made.get());
            }
        });
    }

    @Initializer // build() makes every page
    private void buildAutomation(VBox page) {
        VBox run = section(page, tr("settings.automation.runOnEvent"));
        onAdded = commandField(EngineEvent.Kind.ADDED);
        row(
                Category.AUTOMATION,
                run,
                tr("settings.automation.onAdded"),
                tr("settings.automation.onAdded.desc"),
                onAdded,
                tr("settings.automation.onAdded.keywords"));
        onFinished = commandField(EngineEvent.Kind.FINISHED);
        row(
                Category.AUTOMATION,
                run,
                tr("settings.automation.onFinished"),
                tr("settings.automation.onFinished.desc"),
                onFinished,
                tr("settings.automation.onFinished.keywords"));
        onSeedingDone = commandField(EngineEvent.Kind.SEEDING_DONE);
        row(
                Category.AUTOMATION,
                run,
                tr("settings.automation.onSeedingDone"),
                tr("settings.automation.onSeedingDone.desc"),
                onSeedingDone,
                tr("settings.automation.onSeedingDone.keywords"));
        onUpdated = commandField(EngineEvent.Kind.UPDATED);
        row(
                Category.AUTOMATION,
                run,
                tr("settings.automation.onUpdated"),
                tr("settings.automation.onUpdated.desc"),
                onUpdated,
                tr("settings.automation.onUpdated.keywords"),
                Engine.Capability.MUTABLE);
        Label legend = new Label(tr("settings.automation.placeholders.legend"));
        legend.setWrapText(true);
        legend.getStyleClass().add("settings-row-description");
        run.getChildren().add(legend);
        rows.add(new Row(
                Category.AUTOMATION,
                legend,
                tr("settings.automation.placeholders") + " | " + tr("settings.automation.placeholders.keywords"),
                run));

        VBox notify = section(page, tr("settings.automation.notifications"));
        notifyAdded = notifyBox(EngineEvent.Kind.ADDED);
        row(
                Category.AUTOMATION,
                notify,
                tr("settings.automation.notifyAdded"),
                "",
                notifyAdded,
                tr("settings.automation.notifyAdded.keywords"));
        notifyFinished = notifyBox(EngineEvent.Kind.FINISHED);
        row(
                Category.AUTOMATION,
                notify,
                tr("settings.automation.notifyFinished"),
                "",
                notifyFinished,
                tr("settings.automation.notifyFinished.keywords"));
        notifySeedingDone = notifyBox(EngineEvent.Kind.SEEDING_DONE);
        row(
                Category.AUTOMATION,
                notify,
                tr("settings.automation.notifySeedingDone"),
                "",
                notifySeedingDone,
                tr("settings.automation.notifySeedingDone.keywords"));
        notifyUpdated = notifyBox(EngineEvent.Kind.UPDATED);
        row(
                Category.AUTOMATION,
                notify,
                tr("settings.automation.notifyUpdated"),
                "",
                notifyUpdated,
                tr("settings.automation.notifyUpdated.keywords"),
                Engine.Capability.MUTABLE);
        notifyError = notifyBox(EngineEvent.Kind.ERROR);
        row(
                Category.AUTOMATION,
                notify,
                tr("settings.automation.notifyError"),
                "",
                notifyError,
                tr("settings.automation.notifyError.keywords"));
        Button test = new Button(tr("settings.automation.testNotification"));
        test.setOnAction(e -> testNotification.run());
        row(
                Category.AUTOMATION,
                notify,
                tr("settings.automation.test"),
                tr("settings.automation.test.desc"),
                test,
                tr("settings.automation.test.keywords"));
    }

    private TextField commandField(EngineEvent.Kind kind) {
        TextField field = new TextField();
        field.setPrefColumnCount(30);
        field.setPromptText(tr("settings.automation.command.prompt"));
        TextCommit.onEnterOrBlur(field, () -> loading, now -> {
            if (loading) return;
            settings.setEventCommand(kind, now);
            savedHere();
        });
        return field;
    }

    private CheckBox notifyBox(EngineEvent.Kind kind) {
        CheckBox box = new SettingSwitch();
        box.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setNotifies(kind, now);
            savedHere();
        });
        return box;
    }

    @Initializer // build() makes every page
    private void buildAdding(VBox page) {
        VBox defaults = section(page, tr("settings.adding.defaults"));
        addStartPaused = new SettingSwitch();
        addStartPaused.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setAddStartPaused(now);
            savedHere();
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.startPaused"),
                tr("settings.adding.startPaused.desc"),
                addStartPaused,
                tr("settings.adding.startPaused.keywords"));
        addSequential = new SettingSwitch();
        addSequential.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setAddSequential(now);
            savedHere();
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.sequential"),
                tr("settings.adding.sequential.desc"),
                addSequential,
                tr("settings.adding.sequential.keywords"),
                Engine.Capability.SEQUENTIAL_DOWNLOAD);
        addLayout = new ChoiceBox<>();
        addLayout.getItems().addAll(com.torrenta.engine.FileRenames.Layout.values());
        addLayout.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setAddContentLayout(now);
            savedHere();
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.layout"),
                tr("settings.adding.layout.desc"),
                addLayout,
                tr("settings.adding.layout.keywords"),
                Engine.Capability.CONTENT_LAYOUT);
        addWithoutAsking = new SettingSwitch();
        addWithoutAsking.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setAddWithoutAsking(now);
            savedHere();
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.withoutAsking"),
                tr("settings.adding.withoutAsking.desc"),
                addWithoutAsking,
                tr("settings.adding.withoutAsking.keywords"));
        addUnsafeContent = new ChoiceBox<>();
        // Add anyway is never offered, only shown while the file holds it (SET-16).
        addUnsafeContent.getItems().setAll(SecurityOptions.unsafeChoices(UnsafeContent.SKIP));
        addUnsafeContent.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null || now == UnsafeContent.ADD) return;
            settings.setAddUnsafeContent(now.name());
            savedHere();
            // Once left, Add anyway is gone from the row.
            if (addUnsafeContent.getItems().contains(UnsafeContent.ADD))
                javafx.application.Platform.runLater(
                        () -> addUnsafeContent.getItems().remove(UnsafeContent.ADD));
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.unsafe"),
                tr("settings.adding.unsafe.desc"),
                addUnsafeContent,
                tr("settings.adding.unsafe.keywords"));
        addDedup = new ChoiceBox<>();
        addDedup.getItems().addAll(com.torrenta.engine.DedupMode.values());
        addDedup.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.setAddDedup(now.name());
            savedHere();
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.dedup"),
                tr("settings.adding.dedup.desc"),
                addDedup,
                tr("settings.adding.dedup.keywords"),
                Engine.Capability.DEDUP);
        addProbePrivate = new SettingSwitch();
        addProbePrivate.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setAddProbePrivate(now);
            savedHere();
        });
        row(
                Category.ADDING,
                defaults,
                tr("settings.adding.probePrivate"),
                tr("settings.adding.probePrivate.desc"),
                addProbePrivate,
                tr("settings.adding.probePrivate.keywords"),
                Engine.Capability.SWARM_PREVIEW);

        // Links that are not torrents: curl downloads them, on this machine, whatever the engine.
        VBox links = section(page, tr("settings.adding.links"));
        directCurl = text(Settings.DIRECT_CURL);
        directCurl.setPromptText("curl");
        directCurl.setPrefColumnCount(24);
        row(
                Category.ADDING,
                links,
                tr("settings.adding.curl"),
                tr("settings.adding.curl.desc"),
                directCurl,
                tr("settings.adding.curl.keywords"));
        directActive = intSpinner(1, 20, Settings.DIRECT_ACTIVE);
        row(
                Category.ADDING,
                links,
                tr("settings.adding.linksAtOnce"),
                tr("settings.adding.linksAtOnce.desc"),
                directActive,
                tr("settings.adding.linksAtOnce.keywords"));

        // A file played while it downloads: which player gets it, on this machine.
        VBox playing = section(page, tr("settings.adding.playing"));
        streamPlayer = text(Settings.STREAM_PLAYER);
        streamPlayer.setPromptText(tr("settings.adding.player.prompt"));
        streamPlayer.setPrefColumnCount(24);
        row(
                Category.ADDING,
                playing,
                tr("settings.adding.player"),
                tr("settings.adding.player.desc"),
                streamPlayer,
                tr("settings.adding.player.keywords"),
                Engine.Capability.STREAMING);

        // Updatable torrents (BEP 46): how often a newer version is looked for, and the old one's fate.
        VBox updatable = section(page, tr("settings.adding.updatable"));
        followHours = intSpinner(0, 168, Settings.FOLLOW_HOURS);
        row(
                Category.ADDING,
                updatable,
                tr("settings.adding.followHours"),
                tr("settings.adding.followHours.desc"),
                followHours,
                tr("settings.adding.followHours.keywords"),
                Engine.Capability.MUTABLE);
        followRemoveOld = new SettingSwitch();
        followRemoveOld.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.setFollowRemoveOld(now);
            savedHere();
        });
        row(
                Category.ADDING,
                updatable,
                tr("settings.adding.followRemoveOld"),
                tr("settings.adding.followRemoveOld.desc"),
                followRemoveOld,
                tr("settings.adding.followRemoveOld.keywords"),
                Engine.Capability.MUTABLE);
    }

    @Initializer // build() makes every page
    private void buildConnection(VBox page) {
        VBox listening = section(page, tr("settings.connection.listening"));
        port = intSpinner(1024, 65535, Settings.CONN_PORT);
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.port"),
                tr("settings.connection.port.desc"),
                port,
                tr("settings.connection.port.keywords"));
        randomPort = bool(Settings.CONN_RANDOM_PORT);
        port.disableProperty().bind(randomPort.selectedProperty());
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.randomPort"),
                tr("settings.connection.randomPort.desc"),
                randomPort,
                tr("settings.connection.randomPort.keywords"));
        upnp = bool(Settings.CONN_UPNP);
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.upnp"),
                tr("settings.connection.upnp.desc"),
                upnp,
                tr("settings.connection.upnp.keywords"));
        ipv6 = bool(Settings.CONN_IPV6);
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.ipv6"),
                tr("settings.connection.ipv6.desc"),
                ipv6,
                tr("settings.connection.ipv6.keywords"),
                Engine.Capability.LISTEN_DETAILS);
        listenInterface = text(Settings.CONN_INTERFACE);
        listenInterface.setPrefColumnCount(18);
        listenInterface.setPromptText(tr("settings.connection.interface.prompt"));
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.interface"),
                tr("settings.connection.interface.desc"),
                listenInterface,
                tr("settings.connection.interface.keywords"),
                Engine.Capability.LISTEN_DETAILS);
        exitCheck = bool(Settings.CONN_EXIT_CHECK);
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.exitCheck"),
                tr("settings.connection.exitCheck.desc"),
                exitCheck,
                tr("settings.connection.exitCheck.keywords"),
                Engine.Capability.LISTEN_DETAILS);
        exitCheckUrl = text(Settings.CONN_EXIT_CHECK_URL);
        exitCheckUrl.setPrefColumnCount(18);
        exitCheckUrl.setPromptText(com.torrenta.net.ExitCheck.DEFAULT_URL);
        exitCheckUrl.disableProperty().bind(exitCheck.selectedProperty().not());
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.exitCheckUrl"),
                tr("settings.connection.exitCheckUrl.desc"),
                exitCheckUrl,
                tr("settings.connection.exitCheckUrl.keywords"),
                Engine.Capability.LISTEN_DETAILS);
        pauseWhenExposed = bool(Settings.CONN_PAUSE_WHEN_EXPOSED);
        pauseWhenExposed.disableProperty().bind(exitCheck.selectedProperty().not());
        row(
                Category.CONNECTION,
                listening,
                tr("settings.connection.pauseWhenExposed"),
                tr("settings.connection.pauseWhenExposed.desc"),
                pauseWhenExposed,
                tr("settings.connection.pauseWhenExposed.keywords"),
                Engine.Capability.LISTEN_DETAILS);

        VBox limits = section(page, tr("settings.connection.limits"));
        maxConnections = intSpinner(2, 10_000, Settings.CONN_MAX_CONNECTIONS);
        row(
                Category.CONNECTION,
                limits,
                tr("settings.connection.maxConnections"),
                tr("settings.connection.maxConnections.desc"),
                maxConnections,
                tr("settings.connection.maxConnections.keywords"));
        maxPerTorrent = intSpinner(1, 10_000, Settings.CONN_MAX_PER_TORRENT);
        row(
                Category.CONNECTION,
                limits,
                tr("settings.connection.maxPerTorrent"),
                tr("settings.connection.maxPerTorrent.desc"),
                maxPerTorrent,
                tr("settings.connection.maxPerTorrent.keywords"));
        uploadSlots = intSpinner(1, 1_000, Settings.CONN_UPLOAD_SLOTS);
        row(
                Category.CONNECTION,
                limits,
                tr("settings.connection.uploadSlots"),
                tr("settings.connection.uploadSlots.desc"),
                uploadSlots,
                tr("settings.connection.uploadSlots.keywords"),
                Engine.Capability.UPLOAD_SLOTS);

        VBox proxy = section(page, tr("settings.connection.proxy"));
        proxyType = new ChoiceBox<>();
        proxyType.getItems().addAll(EngineSettings.ProxyType.values());
        proxyType.setConverter(new StringConverter<>() {
            @Override
            public String toString(EngineSettings.ProxyType t) {
                return t == null ? "" : t.label();
            }

            @Override
            public EngineSettings.@Nullable ProxyType fromString(String s) {
                return null;
            }
        });
        proxyType.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.set(Settings.PROXY_TYPE, now.name());
            changed();
        });
        row(
                Category.CONNECTION,
                proxy,
                tr("settings.connection.proxyType"),
                tr("settings.connection.proxyType.desc"),
                proxyType,
                tr("settings.connection.proxyType.keywords"),
                Engine.Capability.PROXY);
        proxyHost = text(Settings.PROXY_HOST);
        proxyHost.setPrefColumnCount(18);
        row(
                Category.CONNECTION,
                proxy,
                tr("settings.connection.proxyHost"),
                tr("settings.connection.proxyHost.desc"),
                proxyHost,
                tr("settings.connection.proxyHost.keywords"),
                Engine.Capability.PROXY);
        proxyPort = intSpinner(1, 65535, Settings.PROXY_PORT);
        row(
                Category.CONNECTION,
                proxy,
                tr("settings.connection.proxyPort"),
                tr("settings.connection.proxyPort.desc"),
                proxyPort,
                tr("settings.connection.proxyPort.keywords"),
                Engine.Capability.PROXY);
        proxyUsername = text(Settings.PROXY_USERNAME);
        row(
                Category.CONNECTION,
                proxy,
                tr("settings.connection.proxyUsername"),
                tr("settings.connection.proxyUsername.desc"),
                proxyUsername,
                tr("settings.connection.proxyUsername.keywords"),
                Engine.Capability.PROXY);
        proxyPassword = new PasswordField();
        TextCommit.onEnterOrBlur(proxyPassword, () -> loading, now -> {
            if (loading) return;
            settings.set(Settings.PROXY_PASSWORD, now);
            changed();
        });
        row(
                Category.CONNECTION,
                proxy,
                tr("settings.connection.proxyPassword"),
                settings.secretsForSessionOnly()
                        ? tr("settings.connection.proxyPassword.desc") + " " + tr("secrets.sessionOnly")
                        : tr("settings.connection.proxyPassword.desc"),
                proxyPassword,
                tr("settings.connection.proxyPassword.keywords"),
                Engine.Capability.PROXY);
        proxyPeers = bool(Settings.PROXY_PEERS);
        row(
                Category.CONNECTION,
                proxy,
                tr("settings.connection.proxyPeers"),
                tr("settings.connection.proxyPeers.desc"),
                proxyPeers,
                tr("settings.connection.proxyPeers.keywords"),
                Engine.Capability.PROXY);
        for (var control : List.of(proxyHost, proxyPort, proxyUsername, proxyPassword, proxyPeers)) {
            control.disableProperty().bind(proxyType.valueProperty().isEqualTo(EngineSettings.ProxyType.NONE));
        }
    }

    @Initializer // build() makes every page
    private void buildProtocol(VBox page) {
        VBox discovery = section(page, tr("settings.protocol.findingPeers"));
        dht = bool(Settings.PROTO_DHT);
        row(
                Category.PROTOCOL,
                discovery,
                tr("settings.protocol.dht"),
                tr("settings.protocol.dht.desc"),
                dht,
                tr("settings.protocol.dht.keywords"));
        pex = bool(Settings.PROTO_PEX);
        row(
                Category.PROTOCOL,
                discovery,
                tr("settings.protocol.pex"),
                tr("settings.protocol.pex.desc"),
                pex,
                tr("settings.protocol.pex.keywords"));
        lsd = bool(Settings.PROTO_LSD);
        row(
                Category.PROTOCOL,
                discovery,
                tr("settings.protocol.lsd"),
                tr("settings.protocol.lsd.desc"),
                lsd,
                tr("settings.protocol.lsd.keywords"));

        VBox transport = section(page, tr("settings.protocol.transport"));
        utp = bool(Settings.PROTO_UTP);
        row(
                Category.PROTOCOL,
                transport,
                tr("settings.protocol.utp"),
                tr("settings.protocol.utp.desc"),
                utp,
                tr("settings.protocol.utp.keywords"));
        encryption = new ChoiceBox<>();
        encryption.getItems().addAll(EngineSettings.Protocol.Encryption.values());
        encryption.setConverter(new StringConverter<>() {
            @Override
            public String toString(EngineSettings.Protocol.Encryption e) {
                return e == null ? "" : e.label();
            }

            @Override
            public EngineSettings.Protocol.@Nullable Encryption fromString(String s) {
                return null;
            }
        });
        encryption.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.set(Settings.PROTO_ENCRYPTION, now.name());
            changed();
        });
        row(
                Category.PROTOCOL,
                transport,
                tr("settings.protocol.encryption"),
                tr("settings.protocol.encryption.desc"),
                encryption,
                tr("settings.protocol.encryption.keywords"));
        anonymous = bool(Settings.PROTO_ANONYMOUS);
        row(
                Category.PROTOCOL,
                transport,
                tr("settings.protocol.anonymous"),
                tr("settings.protocol.anonymous.desc"),
                anonymous,
                tr("settings.protocol.anonymous.keywords"),
                Engine.Capability.ANONYMOUS_MODE);

        VBox trackers = section(page, tr("settings.protocol.trackers"));
        defaultTrackers = new TextArea();
        defaultTrackers.setPrefRowCount(4);
        defaultTrackers.setPrefColumnCount(26);
        defaultTrackers.setPromptText("udp://tracker.example.org:6969/announce");
        TextCommit.onEnterOrBlur(defaultTrackers, () -> loading, now -> {
            if (loading) return;
            settings.set(
                    Settings.PROTO_DEFAULT_TRACKERS, String.join(" ", now.trim().split("\\s+")));
            changed();
        });
        row(
                Category.PROTOCOL,
                trackers,
                tr("settings.protocol.defaultTrackers"),
                tr("settings.protocol.defaultTrackers.desc"),
                defaultTrackers,
                tr("settings.protocol.defaultTrackers.keywords"));
    }

    @Initializer // build() makes every page
    private void buildIpFilter(VBox page) {
        VBox list = section(page, tr("settings.ipFilter.blocklist"));
        ipFilterEnabled = new SettingSwitch();
        ipFilterEnabled.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.set(Settings.IPFILTER_ENABLED, String.valueOf(now));
            savedHere();
            onIpFilterChanged.accept(false);
        });
        row(
                Category.IP_FILTER,
                list,
                tr("settings.ipFilter.enabled"),
                tr("settings.ipFilter.enabled.desc"),
                ipFilterEnabled,
                tr("settings.ipFilter.enabled.keywords"));
        ipFilterUrl = new TextField();
        ipFilterUrl.setPrefColumnCount(16);
        ipFilterUrl.setPromptText("https://…/list.p2p.gz");
        TextCommit.onEnterOrBlur(ipFilterUrl, () -> loading, now -> {
            if (loading) return;
            settings.set(Settings.IPFILTER_URL, now.trim());
            savedHere();
        });
        Button refresh = new Button(tr("settings.ipFilter.downloadNow"));
        refresh.setOnAction(e -> onIpFilterChanged.accept(true));
        row(
                Category.IP_FILTER,
                list,
                tr("settings.ipFilter.url"),
                tr("settings.ipFilter.url.desc"),
                new HBox(6, ipFilterUrl, refresh),
                tr("settings.ipFilter.url.keywords"));
        ipFilterHours = intSpinner(1, 720, Settings.IPFILTER_REFRESH_HOURS);
        row(
                Category.IP_FILTER,
                list,
                tr("settings.ipFilter.refreshHours"),
                tr("settings.ipFilter.refreshHours.desc"),
                ipFilterHours,
                tr("settings.ipFilter.refreshHours.keywords"),
                Engine.Capability.IP_FILTER);
        ipFilterFile = new TextField();
        ipFilterFile.setPrefColumnCount(16);
        ipFilterFile.setPromptText(tr("settings.ipFilter.file.prompt"));
        TextCommit.onEnterOrBlur(ipFilterFile, () -> loading, now -> {
            if (loading) return;
            settings.set(Settings.IPFILTER_FILE, now.trim());
            savedHere();
            onIpFilterChanged.accept(false);
        });
        Button browseFile = new Button(tr("common.browse"));
        browseFile.setOnAction(e -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle(tr("settings.ipFilter.file.chooser"));
            java.io.File chosen = chooser.showOpenDialog(stage);
            if (chosen != null) ipFilterFile.setText(chosen.getAbsolutePath());
        });
        row(
                Category.IP_FILTER,
                list,
                tr("settings.ipFilter.file"),
                tr("settings.ipFilter.file.desc"),
                new HBox(6, ipFilterFile, browseFile),
                tr("settings.ipFilter.file.keywords"),
                Engine.Capability.IP_FILTER);

        VBox bans = section(page, tr("settings.ipFilter.bans"));
        ipFilterBans = new TextArea();
        ipFilterBans.setPrefRowCount(4);
        ipFilterBans.setPrefColumnCount(24);
        ipFilterBans.setPromptText("1.2.3.4\n10.0.0.0/8\n1.2.3.0-1.2.3.255");
        TextCommit.onEnterOrBlur(ipFilterBans, () -> loading, now -> {
            if (loading) return;
            settings.setIpFilterBans(java.util.Arrays.stream(now.trim().split("\\s+"))
                    .filter(t -> !t.isEmpty())
                    .distinct()
                    .toList());
            savedHere();
            onIpFilterChanged.accept(false);
        });
        row(
                Category.IP_FILTER,
                bans,
                tr("settings.ipFilter.banned"),
                tr("settings.ipFilter.banned.desc"),
                ipFilterBans,
                tr("settings.ipFilter.banned.keywords"),
                Engine.Capability.IP_FILTER);
        ipFilterStatusLabel = new Label("");
        ipFilterStatusLabel.getStyleClass().add("settings-row-description");
        ipFilterStatusLabel.setWrapText(true);
        row(
                Category.IP_FILTER,
                bans,
                tr("settings.ipFilter.status"),
                "",
                ipFilterStatusLabel,
                tr("settings.ipFilter.status.keywords"));
    }

    @Initializer // build() makes every page
    private void buildSpeed(VBox page) {
        VBox limits = section(page, tr("settings.speed.limits"));
        speedDown = intSpinner(0, 10_000_000, Settings.SPEED_DOWNLOAD);
        row(
                Category.SPEED,
                limits,
                tr("settings.speed.download"),
                tr("settings.speed.download.desc"),
                speedDown,
                tr("settings.speed.download.keywords"));
        speedUp = intSpinner(0, 10_000_000, Settings.SPEED_UPLOAD);
        row(
                Category.SPEED,
                limits,
                tr("settings.speed.upload"),
                tr("settings.speed.upload.desc"),
                speedUp,
                tr("settings.speed.upload.keywords"));

        VBox alternative = section(page, tr("settings.speed.alternative"));
        altDown = intSpinner(0, 10_000_000, Settings.SPEED_ALT_DOWNLOAD);
        row(
                Category.SPEED,
                alternative,
                tr("settings.speed.altDownload"),
                tr("settings.speed.altDownload.desc"),
                altDown,
                tr("settings.speed.altDownload.keywords"));
        altUp = intSpinner(0, 10_000_000, Settings.SPEED_ALT_UPLOAD);
        row(
                Category.SPEED,
                alternative,
                tr("settings.speed.altUpload"),
                "",
                altUp,
                tr("settings.speed.altUpload.keywords"));
        altOn = bool(Settings.SPEED_ALT_ON);
        row(
                Category.SPEED,
                alternative,
                tr("settings.speed.altOn"),
                tr("settings.speed.altOn.desc"),
                altOn,
                tr("settings.speed.altOn.keywords"));

        VBox schedule = section(page, tr("settings.speed.schedule"));
        scheduleOn = bool(Settings.SPEED_SCHEDULE_ON);
        row(
                Category.SPEED,
                schedule,
                tr("settings.speed.scheduleOn"),
                tr("settings.speed.scheduleOn.desc"),
                scheduleOn,
                tr("settings.speed.scheduleOn.keywords"));
        scheduleFrom = timeField(Settings.SPEED_SCHEDULE_FROM);
        row(
                Category.SPEED,
                schedule,
                tr("settings.speed.from"),
                tr("settings.speed.from.desc"),
                scheduleFrom,
                tr("settings.speed.from.keywords"));
        scheduleTo = timeField(Settings.SPEED_SCHEDULE_TO);
        row(Category.SPEED, schedule, tr("settings.speed.to"), "", scheduleTo, tr("settings.speed.to.keywords"));
        HBox days = new HBox(8);
        for (java.time.DayOfWeek day : java.time.DayOfWeek.values()) {
            CheckBox box = new CheckBox(day.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()));
            box.selectedProperty().addListener((o, was, now) -> {
                if (loading) return;
                settings.set(Settings.SPEED_SCHEDULE_DAYS, Settings.formatDays(selectedDays()));
                changed();
            });
            scheduleDays.put(day, box);
            days.getChildren().add(box);
        }
        row(Category.SPEED, schedule, tr("settings.speed.days"), "", days, tr("settings.speed.days.keywords"));

        // What the machine runs on: the battery everywhere, a metered network where it can be read.
        VBox conditions = section(page, tr("settings.speed.conditions"));
        onBattery = ruleChoice(Settings.SPEED_ON_BATTERY);
        row(
                Category.SPEED,
                conditions,
                tr("settings.speed.onBattery"),
                tr("settings.speed.onBattery.desc"),
                onBattery,
                tr("settings.speed.onBattery.keywords"),
                Engine.Capability.SPEED_CONDITIONS);
        onMetered = ruleChoice(Settings.SPEED_ON_METERED);
        // On every OS (OS-01): macOS says nothing of a metered network, so there the row is
        // disabled, and its note says why, rather than hidden.
        onMetered.setDisable(!com.torrenta.os.Conditions.seesMetered(com.torrenta.Os.name()));
        row(
                Category.SPEED,
                conditions,
                tr("settings.speed.onMetered"),
                tr("settings.speed.onMetered.desc"),
                onMetered,
                tr("settings.speed.onMetered.keywords"),
                Engine.Capability.SPEED_CONDITIONS);

        VBox options = section(page, tr("settings.speed.options"));
        countOverhead = bool(Settings.SPEED_COUNT_OVERHEAD);
        row(
                Category.SPEED,
                options,
                tr("settings.speed.countOverhead"),
                tr("settings.speed.countOverhead.desc"),
                countOverhead,
                tr("settings.speed.countOverhead.keywords"),
                Engine.Capability.OVERHEAD_IN_LIMITS);
    }

    /** A condition's rule: nothing, the alternative pair, or a pause; applied at once. */
    private ChoiceBox<com.torrenta.session.SpeedMode.Rule> ruleChoice(String key) {
        ChoiceBox<com.torrenta.session.SpeedMode.Rule> box = new ChoiceBox<>();
        box.getItems().addAll(com.torrenta.session.SpeedMode.Rule.values());
        box.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.set(key, now.name());
            changed();
        });
        return box;
    }

    @Initializer // build() makes every page
    private void buildQueue(VBox page) {
        VBox queue = section(page, tr("settings.queue.queue"));
        activeDownloads = intSpinner(0, 10_000, Settings.QUEUE_ACTIVE_DOWNLOADS);
        row(
                Category.QUEUE,
                queue,
                tr("settings.queue.activeDownloads"),
                tr("settings.queue.activeDownloads.desc"),
                activeDownloads,
                tr("settings.queue.activeDownloads.keywords"));
        activeSeeds = intSpinner(0, 10_000, Settings.QUEUE_ACTIVE_SEEDS);
        row(
                Category.QUEUE,
                queue,
                tr("settings.queue.activeSeeds"),
                tr("settings.queue.activeSeeds.desc"),
                activeSeeds,
                tr("settings.queue.activeSeeds.keywords"));
        activeLimit = intSpinner(0, 10_000, Settings.QUEUE_ACTIVE_LIMIT);
        row(
                Category.QUEUE,
                queue,
                tr("settings.queue.activeLimit"),
                tr("settings.queue.activeLimit.desc"),
                activeLimit,
                tr("settings.queue.activeLimit.keywords"),
                Engine.Capability.ACTIVE_TOTAL_LIMIT);
        activeChecking = intSpinner(1, EngineSettings.Queue.MAX_CHECKING, Settings.QUEUE_ACTIVE_CHECKING);
        row(
                Category.QUEUE,
                queue,
                tr("settings.queue.activeChecking"),
                tr("settings.queue.activeChecking.desc"),
                activeChecking,
                tr("settings.queue.activeChecking.keywords"),
                Engine.Capability.CHECKING_LIMIT);
        ignoreSlow = bool(Settings.QUEUE_IGNORE_SLOW);
        row(
                Category.QUEUE,
                queue,
                tr("settings.queue.ignoreSlow"),
                tr("settings.queue.ignoreSlow.desc"),
                ignoreSlow,
                tr("settings.queue.ignoreSlow.keywords"));

        VBox share = section(page, tr("settings.queue.share"));
        shareRatio = ratioSpinner(Settings.SHARE_RATIO);
        row(
                Category.QUEUE,
                share,
                tr("settings.queue.shareRatio"),
                tr("settings.queue.shareRatio.desc"),
                shareRatio,
                tr("settings.queue.shareRatio.keywords"));
        shareMinutes = intSpinner(0, 366 * 24 * 60, Settings.SHARE_SEED_MINUTES);
        row(
                Category.QUEUE,
                share,
                tr("settings.queue.shareMinutes"),
                tr("settings.queue.shareMinutes.desc"),
                shareMinutes,
                tr("settings.queue.shareMinutes.keywords"));
        shareAction = new ChoiceBox<>();
        shareAction.getItems().addAll(ShareLimit.Action.values());
        shareAction.setConverter(new StringConverter<>() {
            @Override
            public String toString(ShareLimit.Action action) {
                return action == null ? "" : action.label();
            }

            @Override
            public ShareLimit.@Nullable Action fromString(String s) {
                return null;
            }
        });
        shareAction.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.set(Settings.SHARE_ACTION, now.name());
            changed();
        });
        row(
                Category.QUEUE,
                share,
                tr("settings.queue.shareAction"),
                tr("settings.queue.shareAction.desc"),
                shareAction,
                tr("settings.queue.shareAction.keywords"));
    }

    /** A decimal spinner in tenths, which writes its key as a person would type the number. */
    private Spinner<Double> ratioSpinner(String key) {
        Spinner<Double> spinner = new Spinner<>(new SpinnerValueFactory.DoubleSpinnerValueFactory(0, 1000, 0, 0.1));
        spinner.setEditable(true);
        spinner.setPrefWidth(110);
        Spinners.commitOnBlur(spinner);
        spinner.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.set(key, ShareLimit.formatRatio(now));
            changed();
        });
        return spinner;
    }

    private java.util.Set<java.time.DayOfWeek> selectedDays() {
        java.util.Set<java.time.DayOfWeek> out = java.util.EnumSet.noneOf(java.time.DayOfWeek.class);
        scheduleDays.forEach((day, box) -> {
            if (box.isSelected()) out.add(day);
        });
        return out;
    }

    /** An HH:mm field that writes its key only when the text is a valid time, and marks it when not. */
    private TextField timeField(String key) {
        TextField field = new TextField();
        field.setPrefColumnCount(5);
        TextCommit.onEnterOrBlur(
                field, () -> loading, now -> Settings.parseMinutes(now).isPresent(), now -> {
                    settings.set(key, now.trim());
                    changed();
                });
        return field;
    }

    /** A spinner that writes its key when the value changes, typed or stepped. */
    private Spinner<Integer> intSpinner(int min, int max, String key) {
        Spinner<Integer> spinner = new Spinner<>(new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, min));
        spinner.setEditable(true);
        spinner.setPrefWidth(110);
        // Typed values commit on focus loss as well as Enter, or a typed port is lost on Tab.
        Spinners.commitOnBlur(spinner);
        spinner.valueProperty().addListener((o, was, now) -> {
            if (loading || now == null) return;
            settings.set(key, String.valueOf(now));
            changed();
        });
        return spinner;
    }

    private CheckBox bool(String key) {
        CheckBox box = new SettingSwitch();
        box.selectedProperty().addListener((o, was, now) -> {
            if (loading) return;
            settings.set(key, String.valueOf(now));
            changed();
        });
        return box;
    }

    private TextField text(String key) {
        TextField field = new TextField();
        TextCommit.onEnterOrBlur(field, () -> loading, now -> {
            if (loading) return;
            settings.set(key, now.trim());
            changed();
        });
        return field;
    }

    private void changed() {
        savedHere();
        onEngineSettingsChanged.run();
    }

    /** Puts the stored values into the controls, with the listeners held off. */
    /** How many times the controls were reloaded: the test's. */
    private int reloads;

    int reloadsForTest() {
        return reloads;
    }

    private void reload() {
        reloads++;
        readAutostart();
        shown = showsNow();
        loading = true;
        try {
            keymap.setValue(Keymap.resolve(settings.keymap()));
            refreshKeyDefaults();
            reloadKeys();
            reloadLabels();
            reloadProfiles();
            reloadWatch();
            reloadDefinitions();
            reloadRss();
            rssMinutes.getValueFactory().setValue(settings.rssRefreshMinutes());
            rssAutoDownload.setSelected(settings.rssAutoDownload());
            language.setValue(settings.uiLanguage());
            theme.setValue(
                    Theme.SYSTEM.equals(settings.theme())
                            ? Theme.SYSTEM
                            : Theme.byId(settings.theme(), Theme.DEFAULT).id());
            downloadDir.setText(settings.downloadDir().toString());
            incompleteEnabled.setSelected(settings.incompleteEnabled());
            incompleteDir.setText(settings.incompleteDir().toString());
            partSuffix.setSelected(settings.partSuffix());
            preallocate.setSelected(settings.preallocate());
            updateCheck.setSelected(settings.updateCheck());
            stateColors.setSelected(settings.stateColors());
            simple.setSelected(settings.simple());
            density.setValue(Density.byId(settings.density(), Density.DEFAULT));
            if (!zoom.getItems().contains(settings.uiZoom())) zoom.getItems().add(settings.uiZoom());
            zoom.setValue(settings.uiZoom());
            sidebarPlace.setValue(SidebarPlace.of(settings.sidebar(), settings.sidebarSide()));
            detailPlace.setValue(DetailPlace.of(settings.detailVisible(), settings.detailSide()));
            extendedWindow.setSelected(settings.extendedWindow());
            tray.setSelected(settings.tray());
            closeToTray.setSelected(settings.closeToTray());
            osHandler.setSelected(settings.osHandler());
            osBadge.setSelected(settings.osBadge());
            autostartInTray.setSelected(settings.autostartInTray());
            removeToTrash.setSelected(settings.removeToTrash());
            syncEnabled.setSelected(settings.syncEnabled());
            WebApiConfig remote = settings.webApi();
            remoteEnabled.setSelected(remote.enabled());
            remoteAddress.setText(remote.address());
            remotePort.getValueFactory().setValue(remote.port());
            remoteDomains.setText(String.join(" ", remote.domains()));
            remoteRootFolder.setText(
                    settings.webApiRootFolder().map(Path::toString).orElse(""));
            remoteRoots.setText(String.join(
                    "\n", settings.webApiRoots().stream().map(Path::toString).toList()));
            remoteUsername.setText(remote.username());
            remoteHttpsFile.setText(
                    remote.httpsFile() == null ? "" : remote.httpsFile().toString());
            remoteHttpsPassword.setText(remote.httpsPassword());
            refreshRemotePasswordState();
            syncUrl.setText(settings.syncUrl());
            syncBranch.setText(settings.syncBranch().equals("main") ? "" : settings.syncBranch());
            syncInterval.getValueFactory().setValue(settings.syncIntervalMinutes());
            addStartPaused.setSelected(settings.addStartPaused());
            addSequential.setSelected(settings.addSequential());
            addLayout.setValue(settings.addContentLayout());
            addWithoutAsking.setSelected(settings.addWithoutAsking());
            UnsafeContent unsafe = UnsafeContent.byName(settings.addUnsafeContent());
            addUnsafeContent.getItems().setAll(SecurityOptions.unsafeChoices(unsafe));
            addUnsafeContent.setValue(unsafe);
            addDedup.setValue(com.torrenta.engine.DedupMode.byName(settings.addDedup()));
            addProbePrivate.setSelected(settings.addProbePrivate());
            directCurl.setText(settings.directOptions().curl());
            streamPlayer.setText(settings.get(Settings.STREAM_PLAYER, ""));
            followHours.getValueFactory().setValue(settings.followHours());
            followRemoveOld.setSelected(settings.followRemoveOld());
            directActive.getValueFactory().setValue(settings.directOptions().active());
            AutomationSettings a = settings.automation();
            onAdded.setText(a.onAdded());
            onFinished.setText(a.onFinished());
            onSeedingDone.setText(a.onSeedingDone());
            notifyAdded.setSelected(a.notifyAdded());
            notifyFinished.setSelected(a.notifyFinished());
            notifySeedingDone.setSelected(a.notifySeedingDone());
            notifyError.setSelected(a.notifyError());
            onUpdated.setText(a.onUpdated());
            notifyUpdated.setSelected(a.notifyUpdated());
            EngineSettings e = settings.engineSettings();
            port.getValueFactory().setValue(e.listenPort());
            randomPort.setSelected(e.randomPort());
            upnp.setSelected(e.upnp());
            ipv6.setSelected(e.ipv6());
            listenInterface.setText(e.listenInterface());
            exitCheck.setSelected(settings.exitCheck());
            exitCheckUrl.setText(settings.get(Settings.CONN_EXIT_CHECK_URL, ""));
            pauseWhenExposed.setSelected(settings.pauseWhenExposed());
            maxConnections.getValueFactory().setValue(e.maxConnections());
            maxPerTorrent.getValueFactory().setValue(e.maxConnectionsPerTorrent());
            uploadSlots.getValueFactory().setValue(e.uploadSlots());
            proxyType.setValue(e.proxy());
            proxyHost.setText(e.proxyHost());
            proxyPort.getValueFactory().setValue(e.proxyPort());
            proxyUsername.setText(e.proxyUsername());
            proxyPassword.setText(e.proxyPassword());
            proxyPeers.setSelected(e.proxyPeers());
            EngineSettings.Protocol p = e.protocol();
            dht.setSelected(p.dht());
            pex.setSelected(p.pex());
            lsd.setSelected(p.lsd());
            utp.setSelected(p.utp());
            encryption.setValue(p.encryption());
            anonymous.setSelected(p.anonymous());
            defaultTrackers.setText(String.join("\n", p.defaultTrackers()));
            ipFilterEnabled.setSelected(settings.ipFilterEnabled());
            ipFilterUrl.setText(settings.ipFilterUrl());
            ipFilterHours.getValueFactory().setValue(settings.ipFilterRefreshHours());
            ipFilterFile.setText(settings.ipFilterFile());
            ipFilterBans.setText(String.join("\n", settings.ipFilterBans()));
            ipFilterStatusLabel.setText(ipFilterStatus.get());
            EngineSettings.Speed sp = e.speed();
            speedDown.getValueFactory().setValue(sp.download());
            speedUp.getValueFactory().setValue(sp.upload());
            altDown.getValueFactory().setValue(sp.alternativeDownload());
            altUp.getValueFactory().setValue(sp.alternativeUpload());
            altOn.setSelected(sp.alternativeOn());
            scheduleOn.setSelected(sp.scheduleOn());
            scheduleFrom.setText(Settings.formatMinutes(sp.scheduleFrom()));
            scheduleTo.setText(Settings.formatMinutes(sp.scheduleTo()));
            scheduleDays.forEach((day, box) -> box.setSelected(sp.scheduleDays().contains(day)));
            countOverhead.setSelected(sp.countOverhead());
            onBattery.setValue(com.torrenta.session.SpeedMode.Rule.byName(settings.get(Settings.SPEED_ON_BATTERY, "")));
            onMetered.setValue(com.torrenta.session.SpeedMode.Rule.byName(settings.get(Settings.SPEED_ON_METERED, "")));
            EngineSettings.Queue q = e.queue();
            activeDownloads.getValueFactory().setValue(q.activeDownloads());
            activeSeeds.getValueFactory().setValue(q.activeSeeds());
            activeLimit.getValueFactory().setValue(q.activeLimit());
            activeChecking.getValueFactory().setValue(q.activeChecking());
            ignoreSlow.setSelected(q.ignoreSlowTorrents());
            shareRatio.getValueFactory().setValue(q.share().ratio());
            shareMinutes.getValueFactory().setValue(q.share().seedingMinutes());
            shareAction.setValue(q.share().action());
        } finally {
            loading = false;
        }
    }
}
