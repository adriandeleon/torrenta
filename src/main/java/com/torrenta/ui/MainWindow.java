package com.torrenta.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.value.ObservableBooleanValue;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.ProgressBarTableCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import com.torrenta.AppInfo;
import com.torrenta.automation.Automation;
import com.torrenta.content.UnsafeContent;
import com.torrenta.engine.AddRequest;
import com.torrenta.engine.Category;
import com.torrenta.engine.Connectivity;
import com.torrenta.engine.Engine;
import com.torrenta.engine.EngineEvent;
import com.torrenta.engine.EngineException;
import com.torrenta.engine.EngineProfile;
import com.torrenta.engine.Inputs;
import com.torrenta.engine.LinkRequest;
import com.torrenta.engine.QueueOrder;
import com.torrenta.engine.ShareLimit;
import com.torrenta.engine.SwarmPreview;
import com.torrenta.engine.Torrent;
import com.torrenta.engine.TorrentDetail;
import com.torrenta.engine.TorrentLabels;
import com.torrenta.engine.TorrentLimits;
import com.torrenta.engine.TorrentPreview;
import com.torrenta.engine.WatchFolders;
import com.torrenta.net.ExitCheck;
import com.torrenta.net.InterfaceWatch;
import com.torrenta.net.LeakCheck;
import com.torrenta.net.TorrentFetch;
import com.torrenta.os.Autostart;
import com.torrenta.os.Badge;
import com.torrenta.os.BadgeState;
import com.torrenta.os.Badges;
import com.torrenta.os.Handlers;
import com.torrenta.os.MacHandlers;
import com.torrenta.report.ProblemReport;
import com.torrenta.report.Redactor;
import com.torrenta.rss.Article;
import com.torrenta.rss.Feed;
import com.torrenta.rss.RssService;
import com.torrenta.rss.RssStore;
import com.torrenta.search.DeclarativeProvider;
import com.torrenta.search.SearchProvider;
import com.torrenta.search.SearchResult;
import com.torrenta.search.TorznabEndpoint;
import com.torrenta.search.TorznabProvider;
import com.torrenta.session.AddDefaults;
import com.torrenta.session.IpFilterController;
import com.torrenta.session.RuleAdd;
import com.torrenta.session.Session;
import com.torrenta.session.SpeedHistory;
import com.torrenta.store.CommandRenames;
import com.torrenta.store.DefinitionStore;
import com.torrenta.store.LabelStore;
import com.torrenta.store.ProfileStore;
import com.torrenta.store.SearchProviderStore;
import com.torrenta.store.Settings;
import com.torrenta.store.WatchFolderStore;
import com.torrenta.sync.SyncLabels;
import com.torrenta.tray.TorrentaTray;
import com.torrenta.tray.Trays;
import com.torrenta.update.ReleaseInfo;
import com.torrenta.update.UpdateService;
import com.torrenta.webapi.SessionBackend;
import com.torrenta.webapi.WebApiConfig;
import com.torrenta.webapi.WebApiService;
import org.jspecify.annotations.Nullable;

import static com.torrenta.i18n.Messages.tr;

/**
 * The one window: a menu bar, a filter box over the torrent list, a status bar, and the command
 * palette over all of it.
 *
 * <p>The engine arrives after the window is up ({@link #engineReady}), because loading it takes
 * longer than a first frame should. Until then inputs queue. Once it is there a worker polls it
 * once a second and hands the FX thread a fresh list, which {@link TorrentRows} reconciles into the
 * rows the table already shows; nothing on the FX thread ever calls into the engine. Every action
 * on a selection runs on a virtual thread and reports to the status bar.
 */
public final class MainWindow {

    private static final Logger LOG = Logger.getLogger(MainWindow.class.getName());

    private final Stage stage;
    private final Settings settings;
    private final Consumer<String> opener;
    private final ActionLabel status = new ActionLabel();
    /** The status bar's rates, each with its last minute drawn beside it. */
    private final Label downRate = new Label();

    private final Label upRate = new Label();
    private final Sparkline downSpark = new Sparkline(Sparkline.Series.DOWN, 64, 14);
    private final Sparkline upSpark = new Sparkline(Sparkline.Series.UP, 64, 14);
    // The status bar's network half (NetworkStatus): port with its dot, DHT, free space.
    private final ActionLabel portStatus = new ActionLabel();
    private final Region portDot = new Region();
    /** The leak check's shield, beside the port: hidden while nothing is bound. */
    private final ActionLabel leakPill = new ActionLabel();

    private LeakCard leakCard;
    /** The exit check's last answers; written by its worker, read by the poll. */
    private volatile ExitCheck.Exits exits = ExitCheck.Exits.NONE;
    /** An exit check is out; the card's Check now waits on it. */
    private volatile boolean exitChecking;
    /** Check now was pressed: the next poll asks whatever the interval says. */
    private volatile boolean exitCheckWanted;
    /** Poll thread: the binding and the swarm's view the last exit check was asked for. */
    private String exitAskedFor = "";
    /** Poll thread: the torrents pauseWhenExposed paused, to resume when protected. */
    private Set<String> exposureHeld = Set.of();

    private final Tooltip portTip = Tooltips.of();
    private final ActionLabel dhtStatus = new ActionLabel();
    private final ActionLabel freeStatus = new ActionLabel();
    private final Tooltip freeTip = Tooltips.of();
    /** Poll thread only: running time on an unproven port, and the last free-space reading. */
    private final NetworkStatus.Clock portClock = new NetworkStatus.Clock();

    /** 0 until the first reading. */
    private long freeCheckedAt;

    /** Written by the reading thread after the first look; the poll reads the latest. */
    private volatile Optional<NetworkStatus.Free> free = Optional.empty();

    private volatile boolean freeReading;
    private final TorrentRows rows = new TorrentRows();
    private final FilteredList<TorrentRow> filtered = new FilteredList<>(rows.list());
    private final TextField filter = new TextField();
    /** The omnibox as a value: chips and text; the field and the chip row draw it. */
    private Omnibox omnibox = Omnibox.EMPTY;
    /** The omnibox holds a query that Save Filter as View can keep. */
    private final javafx.beans.property.BooleanProperty filterSaveable =
            new javafx.beans.property.SimpleBooleanProperty();
    /** The last poll's torrents, for a sidebar refresh that cannot wait for the next one. */
    private List<Torrent> lastSnapshot = List.of();
    /** A name the capture hook types into Save Filter as View's prompt; null for a person's. */
    private @Nullable String saveViewForCapture;

    private final HBox chipRow = new HBox(4);
    /** Set while the field's text is being written from the value, so the listener stays quiet. */
    private boolean settingFilter;

    private ToolBar toolbar;
    private final StackPane host = new StackPane();
    private final CommandPalette palette;
    /**
     * Every chord in force, by command id (or the {@link Chords} table's own name): the defaults
     * with the user's key bindings laid over them by {@link #applyKeybindings}. A null value is a
     * command the user has left with none.
     */
    private Map<String, @Nullable KeyCombination> keyChords = Chords.all();
    /** The commands as built, on their default chords; {@link #commands} is these, rebound. */
    private List<Command> baseCommands = List.of();
    /** The scene accelerators {@link #applyKeybindings} put in, so the next pass can take them out. */
    private final List<KeyCombination> sceneChords = new ArrayList<>();

    private Label filterBadge;

    private Button paletteButton;
    private MenuItem paletteItem;
    private final EventLog log = new EventLog();
    /** Built on first open (PERF-14): {@link #logWindow()}, {@link #statsWindow()}. */
    private @Nullable LogWindow logWindowBuilt;

    private @Nullable StatisticsWindow statsWindowBuilt;
    /** Whether the poll should read the engine's counters: only while the Statistics window shows. */
    private volatile boolean statsWanted;
    /** The window's bounds when last neither maximised nor minimised; what is saved. */
    private WindowGeometry.Bounds normalBounds;
    /** What the status bar has said; the popup over it shows the history. */
    private final MessageLog messages = new MessageLog();

    private HBox statusBar;
    private final MessageLogPopup messagePopup;
    /** Built on first use: most sessions never open it. */
    private @Nullable DebugLogWindow debugLogWindow;
    /** Help → Report a Problem, built on first use like the debug log's. */
    private @Nullable ReportProblemWindow reportWindow;
    /** The list's names and the engine when the report was asked for, read by its worker; FX-written. */
    private volatile List<String> reportNames = List.of();

    private volatile String reportEngine = "";
    /** Where the session logs are, for the problem report. */
    private final Path configDir;

    private final ActionLabel errorBadge = new ActionLabel();

    /**
     * Log records, engine events and a command's output lines, handed to the FX thread in batches
     * (PERF-07): one queue, so they stay in the order they came.
     */
    private final FxBatch<Runnable> streamed = new FxBatch<>(batch -> batch.forEach(Runnable::run));
    /** The window is focused, showing and not minimised: set on the FX thread, read anywhere. */
    private volatile boolean windowInFront;
    /** {@link MessageLog#unreadErrors}, for the badge to bind to; set on the FX thread. */
    private final javafx.beans.property.IntegerProperty unreadErrors =
            new javafx.beans.property.SimpleIntegerProperty(this, "unreadErrors", 0);

    private TableView<TorrentRow> table;
    /** The table and, over it until the first torrent, the welcome. */
    private StackPane centre;

    private Welcome welcome;
    /** Two-line or one-line rows; each remembers its own columns. */
    private Density density = Density.DEFAULT;
    /** The columns as built, before any remembered layout: compact's default. */
    private String builtInLayout = "";
    /** The key the columns showing are remembered under: {@link SimpleMode#columnsKey}. */
    private String columnsKey = Settings.TABLE_COLUMNS_COMFORTABLE;

    private final java.util.Map<Density, MenuRow> densityItems = new java.util.EnumMap<>(Density.class);
    private List<Command> commands = List.of();
    private @Nullable AddDialog currentDialog;
    private @Nullable CreateDialog createDialog;
    private @Nullable LimitsDialog limitsDialog;
    private @Nullable TagsDialog tagsDialog;
    private @Nullable LocationDialog locationDialog;
    /** A folder the capture hook wants typed into the next Set Location dialog, or null. */
    private @Nullable String locationForCapture;

    private @Nullable LinkDialog linkDialog;
    /** File → Import from another client…, while it is open. */
    private @Nullable ImportDialog importDialog;
    /** The capture hook's folder for the next Import dialog, instead of the ones found on this machine. */
    private @Nullable Path importFolderForCapture;
    /** The capture hook's Import, pressed once the next dialog's rows are in. */
    private boolean importConfirmForCapture;
    /** Links that arrived while the Add Link dialog was open, each asked about in turn. */
    private final java.util.ArrayDeque<String> linksWaiting = new java.util.ArrayDeque<>();
    /** A name the capture hook types into the Add Link dialog when it opens. */
    private @Nullable String linkNameForCapture;
    /** A choice or text prompt of the category commands, while one is up. */
    private javafx.scene.control.@Nullable Dialog<?> promptDialog;

    private final LabelStore labels;
    private final WatchFolderStore watchStore;
    private final SearchProviderStore searchStore;
    private final DefinitionStore definitionStore;
    /** One connection pool for every search provider. */
    private final java.net.http.HttpClient searchClient = TorznabProvider.defaultClient();
    /** The definition problems already said in the log, so a broken file is reported once. */
    private final Set<String> reportedDefinitionProblems = new java.util.HashSet<>();

    /** Runs the person's commands and shows notifications; made with the engine in {@link #listenTo}. */
    private Sidebar sidebar;

    private SidebarSelection sidebarSelection = SidebarSelection.ALL;
    private String lastClipboardOffer = "";
    private final DetailPane detail = new DetailPane();
    private SearchPane searchPane;
    private final RssStore rssStore;
    /** The reader: its own schedule, a virtual thread per fetch, listeners on the FX thread. */
    private final RssService rss;

    private RssPane rssPane;
    /** The transfers (sidebar, filter, list, detail), Search and RSS share the centre. */
    private javafx.scene.Node transfersView;
    /** The centre's panes by view: the one for {@link #view} is shown and managed, the rest neither. */
    private final Map<View, javafx.scene.Node> panes = new EnumMap<>(View.class);
    /** The view showing; FX thread. */
    private View view = View.TRANSFERS;
    /** The row above the centre that says which view is showing. */
    private ViewStrip viewStrip;

    private final UpdateService updates = new UpdateService();
    /** Built on first open (PERF-14): {@link #settingsWindow()}; {@link #settingsShowing()} builds nothing. */
    private @Nullable SettingsWindow settingsWindowBuilt;

    private MenuItem downloadUpdateItem;
    private MenuBar menuBar;
    private MenuItem skipUpdateItem;
    private final ActionLabel updateBadge = new ActionLabel();
    private final ActionLabel altSpeedToggle = new ActionLabel();
    /** View → Alternative Speed Limits, checked while they are in force. */
    private MenuRow altSpeedItem;
    /** Whether the alternative limits were in force at the last refresh, on the FX thread. */
    private boolean altSpeedOn;

    private @Nullable ReleaseInfo availableUpdate;
    /** An update is offered: the Help menu's Download and Skip commands' gate. */
    private final javafx.beans.property.SimpleBooleanProperty updateOffered =
            new javafx.beans.property.SimpleBooleanProperty(false);
    /** A saved view is chosen in the sidebar: the view commands' gate. */
    private final javafx.beans.property.SimpleBooleanProperty viewChosen =
            new javafx.beans.property.SimpleBooleanProperty(false);
    /** The sidebar's menu on a saved view, which the view commands run too. */
    private final ViewActions viewActions = new ViewActions();
    /** A check is running; and the last one's failure this session, null when it answered. */
    private boolean updateChecking;
    /** Whether a check has answered in this run, without an error: what "up to date" needs (ABOUT-04). */
    private boolean updateAnswered;

    private @Nullable String updateError;
    private SettingsSync sync;
    private final ActionLabel syncBadge = new ActionLabel(tr("status.syncProblem"));
    private @Nullable Alert aboutDialog;
    private @Nullable PautaWindow pautaWindow;
    /** On the sidebar when it sits on the right: the rule faces the list. */
    private static final javafx.css.PseudoClass BESIDE = javafx.css.PseudoClass.getPseudoClass("right");

    private SplitPane split;
    /** The sidebar's frame: it sits on this pane's left or right. */
    private BorderPane transfersFrame;
    /** Where the detail pane is now; {@link #setDetailPlace} moves it. */
    private DetailPlace detailPlace = DetailPlace.HIDDEN;

    private MenuRow detailItem;
    private MenuRow detailBottomItem;
    private MenuRow sidebarRightItem;
    /**
     * Simple mode in force ({@link SimpleMode#active}): the saved switch or {@code --simple}. The
     * commands it leaves out are and-ed with its negation, so their chords and palette rows are
     * dead too, not only their menu items.
     */
    private final javafx.beans.property.BooleanProperty simpleOn = new javafx.beans.property.SimpleBooleanProperty();
    /** {@code --simple}: on for this session, the saved switch untouched; a toggle in the window ends it. */
    private boolean simpleForSession;

    private @Nullable MenuRow simpleItem;
    private @Nullable Button simpleButton;
    /** The menu items that are not commands and that Simple mode hides: the sidebar's, the density's. */
    private final List<MenuItem> fullOnlyItems = new ArrayList<>();
    /** The list's context menu and the detail header's ···, tidied with the menu bar's. */
    private final List<ContextMenu> torrentMenus = new ArrayList<>();
    /** On the Simple mode button while the mode is on, as a toggle reads. */
    private static final javafx.css.PseudoClass ON = javafx.css.PseudoClass.getPseudoClass("on");

    private volatile @Nullable String detailId;
    private volatile boolean detailWanted;
    /** What the showing tab needs read ({@link DetailParts}); set on the FX thread, read by the poll. */
    private volatile Set<TorrentDetail.Part> detailParts = DetailParts.OVERVIEW;
    /** A {@link #refreshDetailNow} waiting on the poll thread; later requests ride on it. */
    private final java.util.concurrent.atomic.AtomicBoolean detailRefreshQueued =
            new java.util.concurrent.atomic.AtomicBoolean();
    /**
     * The main window is showing and not minimised ({@link PollWork#onScreen}); set on the FX
     * thread from the stage's showing and iconified properties, read by the poll, which draws
     * nothing while it is false.
     */
    private volatile boolean windowOnScreen;
    /** The last poll's frame, drawn or not, for {@link #drawNow} when the window comes back. */
    private volatile @Nullable Frame lastFrame;
    /** A {@link #drawNow} waiting on the poll thread; later requests ride on it. */
    private final java.util.concurrent.atomic.AtomicBoolean drawQueued =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** For the capture hook: ticks drawn and skipped, catch-ups and how long the last one took. */
    private final java.util.concurrent.atomic.AtomicInteger ticksDrawn =
            new java.util.concurrent.atomic.AtomicInteger();

    private final java.util.concurrent.atomic.AtomicInteger ticksSkipped =
            new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger catchUps = new java.util.concurrent.atomic.AtomicInteger();
    private volatile long backOnScreenAt;
    private volatile long catchUpMillis = -1;
    /** The global share limit as the poll thread applies it; refreshed with the engine settings. */
    /** Per-torrent share limits as of the last poll, for the status sentences ("ratio 1.2 of 2"). */

    /**
     * Set on the FX thread, read by the poll thread and workers: volatile, and copied to a local
     * before use, since a profile switch sets it to null while a poll may still be running.
     */
    private volatile @Nullable Engine engine;

    private String engineDescription = "";
    /** What the engine can do; everything until one has started. Read by workers, set on the FX thread. */
    private volatile Engine.Capabilities capabilities = Engine.Capabilities.ALL;
    /**
     * One switch per capability. A command behind a missing one is disabled as well as hidden, so
     * its chord and its palette entry are dead too, not only its menu item.
     */
    private final java.util.Map<Engine.Capability, javafx.beans.property.BooleanProperty> capabilityOn =
            new java.util.EnumMap<>(Engine.Capability.class);
    /** Every menu item made for a command, by id, so a missing capability can hide them all. */
    private final java.util.Map<String, List<MenuItem>> commandItems = new java.util.HashMap<>();

    private final java.util.Map<String, Button> commandButtons = new java.util.HashMap<>();
    /** The profile the engine is built from; the local one until App says otherwise. */
    private EngineProfile profile = EngineProfile.LOCAL;

    private final ProfileStore profiles;
    /** The engine could not start: the empty state says why and offers Retry and another profile. */
    private final javafx.beans.property.BooleanProperty engineDown = new javafx.beans.property.SimpleBooleanProperty();
    /** Bumped on the FX thread whenever a "pick files when ready" mark is set or cleared. */
    /** What this machine publishes, by the current version's id; FX thread. */
    private Map<String, com.torrenta.engine.Publication> publishedById = Map.of();
    /** Bumped when {@link #publishedById} changes, for the commands' bindings. */
    private final javafx.beans.property.IntegerProperty publicationMarks =
            new javafx.beans.property.SimpleIntegerProperty();

    private final javafx.beans.property.IntegerProperty pickFilesMarks =
            new javafx.beans.property.SimpleIntegerProperty();

    private VBox engineProblem;

    private Label engineProblemText;
    /** What the daemon's own blocklist fetch last said, for the IP filter page of a remote engine. */
    /** Opened when the engine is up: a rule's add from a feed fetched before then waits on it. */
    private final java.util.concurrent.CountDownLatch engineUp = new java.util.concurrent.CountDownLatch(1);

    /** The engine's poll, its share limits and its speed schedule, without the window (roadmap 1.2). */
    private final Session session;

    /** Remote access, qBittorrent's API over the session (roadmap 1.2); off unless Settings says. */
    private final WebApiService webApi;

    /** The tray icon once one has come up, else null; set on the FX thread, read by the poll. */
    private volatile @Nullable TorrentaTray tray;
    /** Why there is no tray, once an attempt has said; empty before one and while there is one. */
    private volatile String trayReason = "";
    /** What the tray was last given, so an equal snapshot costs no round trip; poll thread. */
    private volatile TrayStatus trayStatus = TrayStatus.starting();
    /** The window is hidden behind the tray icon, not closed: {@code onHidden} tears nothing down. */
    private boolean hiddenToTray;
    /** Quit was asked for: a close request is not a close-to-tray, and teardown runs once. */
    private boolean quitting;

    /** The dock or launcher badge once one has come up, else null; set on the FX thread, read by the poll. */
    private volatile @Nullable Badge badge;
    /** Why there is no badge, once an attempt has said; empty before one and while there is one. */
    private volatile String badgeReason = "";
    /** What the badge was last given, so an equal snapshot costs nothing; poll thread. */
    private volatile BadgeState badgeState = BadgeState.idle();
    /** The single-instance lock's description, for the capture hook; set by App. */
    private volatile String instanceDescription = "none";
    /** What the last handler registration said, for the capture hook. */
    private volatile String handlerOutcome = "";
    /** {@code --minimized}: come up behind the tray icon, or minimised when there is none. */
    private boolean startMinimized;
    /** How the tray icon is made; a test's stand-in through {@link #setTrayMaker}. */
    private TrayMaker trayMaker = TrayMaker.SYSTEM;
    /** How many times this run's tray has failed to come up, for {@link TrayStart#tryAgain}. */
    private int trayFailures;
    /** What the start's look at the start-at-login entry found, for the capture hook. */
    private volatile String autostartOutcome = "";
    /** Which desktop open handlers are installed (macOS), or why none. */
    private volatile String openHandlers = "";

    private boolean shutDown;

    /**
     * @param opener opens a URI with the desktop (a folder, later a web page); the application's
     *     host services, which only the {@code Application} can hand out
     */
    public MainWindow(Stage stage, Settings settings, Path configDir, Consumer<String> opener) {
        this(stage, settings, configDir, opener, Stores.load(configDir));
    }

    /** With the stores read already, off the FX thread (PERF-01): {@code App.start}'s. */
    public MainWindow(Stage stage, Settings settings, Path configDir, Consumer<String> opener, Stores stores) {
        this.stage = stage;
        this.settings = settings;
        this.opener = opener;
        this.configDir = configDir;
        // Before anything is built: the commands are gated on it and the sidebar placed by it.
        simpleOn.set(settings.simple());
        for (Engine.Capability c : Engine.Capability.values()) {
            capabilityOn.put(c, new javafx.beans.property.SimpleBooleanProperty(true));
        }
        this.profiles = stores.profiles();
        this.labels = stores.labels();
        this.watchStore = stores.watchFolders();
        this.searchStore = stores.searchProviders();
        this.definitionStore = stores.definitions();
        this.rssStore = stores.rss();
        // A store's file written off the FX thread that failed is said here, as an error (PERF-01).
        com.torrenta.store.StoreWrites.setOnFailure(
                why -> Platform.runLater(() -> say("status.storeWriteFailed", why)));
        this.session =
                new Session(settings, configDir, labels, watchStore, rssStore, Platform::runLater, new SessionHost());
        session.addListener(this::polled);
        // What arrived before an engine was up, once one is; after engineReady on the FX thread.
        session.setInputHandler(text -> Platform.runLater(() -> addInput(text)));
        // Read on the automation's threads: a notification only while the window is not in front.
        stage.focusedProperty()
                .addListener((o, was, now) -> windowInFront = now && stage.isShowing() && !stage.isIconified());
        stage.iconifiedProperty().addListener((o, was, now) -> windowInFront = stage.isFocused() && !now);
        stage.showingProperty().addListener((o, was, now) -> windowInFront = now && stage.isFocused());
        session.setWindowInFront(() -> windowInFront);
        // "Follow the system": the desktop's light or dark, as it changes (ICON-16).
        Theme.followSystem(settings::theme, followTheme);
        // The battery and the network's cost, off the FX thread: on Linux it is the system bus.
        Thread.ofVirtual()
                .name("conditions")
                .start(() -> session.setConditions(com.torrenta.os.SystemConditions.create()));
        this.rss = session.rss();
        SessionBackend remote = new SessionBackend(session, settings, labels);
        // A client changed the settings (setPreferences, the speed mode): the pages show what is now true.
        remote.setOnSettingsChanged(() -> Platform.runLater(this::showRemoteSettings));
        this.webApi = new WebApiService(remote, System::currentTimeMillis);
        stage.setTitle(AppInfo.NAME);
        // Before anything else touches the stage: initStyle throws once a stage has been shown, and
        // the setting is read here, once, which is why it applies on restart.
        if (ExtendedWindow.enabled(settings.extendedWindow(), com.torrenta.Os.name())) {
            try {
                stage.initStyle(StageStyle.EXTENDED);
            } catch (RuntimeException e) {
                // A window is not something a chrome preference gets to prevent: fall back to a
                // decorated one if the platform rejects extended decorations despite the OS gate.
                LOG.log(Level.WARNING, "Extended window unavailable; using a decorated window", e);
            }
        }

        BorderPane root = new BorderPane();
        table = buildTable();
        javafx.scene.Node centreNode = buildCenter();
        contentArea = centreNode;
        root.setCenter(centreNode);
        statusBar = buildStatusBar();
        // Shown unless the person hid it (WIN-01): View → Status Bar, kept as ui.statusBar.
        statusBar.setVisible(settings.statusBar());
        statusBar.managedProperty().bind(statusBar.visibleProperty());
        statusBar.visibleProperty().addListener((o, was, now) -> {
            settings.setStatusBar(now);
            settings.saveLater();
        });
        root.setBottom(statusBar);
        baseCommands = buildCommands();
        commands = baseCommands;
        installWelcome();
        // The toolbar first: the View menu's check item binds to its visibility.
        HBox bar = buildToolbar();
        // An extended window has no system title bar, so the menu bar takes its place; asking the
        // stage rather than re-reading the setting means the two can never disagree once built.
        MenuBar menuBar = buildMenuBar();
        // One chrome band (TBAR-06): the menu bar, the toolbar and, under them, the view strip share
        // one ground with no hairline between them; app.css's .chrome-band.
        VBox band = new VBox(
                stage.getStyle() == StageStyle.EXTENDED ? ExtendedWindow.header(menuBar, stage) : menuBar, bar);
        band.getStyleClass().add("chrome-band");
        root.setTop(band);
        table.setContextMenu(ContextMenus.register(buildContextMenu()));
        ContextMenus.keyboardOpensTheSelectedRow(table);
        ContextMenus.installEverywhere();
        // The detail header's buttons and the diagnosis's remedies run the same commands.
        detail.setCommands(
                id -> commands.stream().filter(c -> c.id().equals(id)).findFirst());
        detail.setMoreMenu(buildContextMenu());
        detail.setTabMenu(new ContextMenu(menuItem("tool.detail"), menuItem("view.detailSide")));
        detail.setEvents(log.events());
        detail.setFilesToChoose(settings::filesToPick);
        // The rows' sentence reads the mark; equal snapshots redraw nothing, so a change of it does.
        pickFilesMarks.addListener(o -> table.refresh());
        palette = new CommandPalette(
                host, this::focusList, Chords.of("palette.show").getDisplayText());
        palette.setReasons(c -> unavailableReason(c.id()));
        palette.setResolver(this::typedCommand);
        // The palette's button looks on while the palette is up (TBAR-07), as Simple mode's does.
        palette.showingProperty().addListener((o, was, now) -> paletteButton.pseudoClassStateChanged(ON, now));
        palette.rebind(Chords.of("palette.show").getDisplayText(), paletteKeys(), List.of());
        detail.setSpeedWindow(settings.statsWindowSeconds());
        detail.setOnSpeedWindowChanged(this::rememberStatsWindow);
        messagePopup = new MessageLogPopup(host, statusBar, messages, this::focusList);
        leakCard = new LeakCard(
                host, statusBar, this::focusList, () -> exitCheckWanted = true, () -> openSettingsPage("CONNECTION"));
        applyAppearance();
        session.open();
        sync = new SettingsSync(settings, labels, searchStore, definitionStore, configDir, new SyncHost());
        applyRemoteAccess(status -> {
            SettingsWindow shown = settingsWindowBuilt;
            if (shown != null) shown.showRemoteStatus(status);
        });
        sync.addListener(() -> {
            boolean problem = sync.state().phase() == SettingsSync.Phase.PROBLEM;
            syncBadge.setVisible(problem);
            syncBadge.setManaged(problem);
        });
        // A save that changed what travels (a Settings change, a column drag) is a reason to sync
        // soon; the service ignores its own, and those of this machine's keys alone. Saves happen
        // on the FX thread, but the listener does not assume it.
        settings.setOnSaved(() -> Platform.runLater(() -> {
            sync.settingsSaved();
            // The download folder may have moved in Settings; the welcome's footer names it.
            showDownloadFolder(welcome);
        }));
        // So is a category or tag added or deleted; the lists travel with the settings.
        labels.setOnChanged(() -> Platform.runLater(sync::markDirty));
        detail.setOnBanPeer(this::banPeer);
        detail.setOnCopyPeer(address -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(address);
            Clipboard.getSystemClipboard().setContent(content);
            say("status.copied.address", address);
        });
        detail.setOnCopyCommand(command -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(command);
            Clipboard.getSystemClipboard().setContent(content);
            say("status.copied.command");
        });
        log.installLogBridge(streamed::add);
        reportDefinitionProblems();
        host.getChildren().add(root);

        WindowGeometry.Bounds opening = openingBounds();
        Scene scene = new Scene(host, opening.width(), opening.height());
        watchContentFocus(scene);
        scene.getStylesheets().add(UiZoom.sheet("app.css"));
        Fonts.installUiFont(scene);
        // The scene accelerators (the filter's, the palette's, the logs', Ctrl+1/2/3 …) are put in
        // by applyKeybindings, once the scene is the stage's, and moved by it after every rebind.
        // Shortcut+Alt+1…9 choose the saved views in order, unless a text field has the focus:
        // Ctrl+Alt is AltGr on many layouts, and what it types there is the field's.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (scene.getFocusOwner() instanceof javafx.scene.control.TextInputControl) return;
            for (int n = 1; n <= 9; n++) {
                if (matches("filter.savedView." + n, e)) {
                    chooseSavedView(n);
                    e.consume();
                    return;
                }
            }
        });
        // Shortcut+Z takes back the newest undoable action, unless a text field has the focus: there
        // it is the field's own undo, which a scene accelerator would steal.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (scene.getFocusOwner() instanceof javafx.scene.control.TextInputControl) return;
            if (matches("edit.undo", e)) {
                undoNewest();
                e.consume();
            }
        });
        // Ctrl+Tab and Ctrl+Shift+Tab cycle the views. A filter, ahead of focus traversal, which
        // would otherwise take Ctrl+Tab out of the table; Control on every platform, since Cmd+Tab
        // is macOS's own application switcher and never reaches the window.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            boolean next = matches("view.next", e);
            if (next || matches("view.previous", e)) {
                show(next ? ViewSwitch.next(view) : ViewSwitch.previous(view));
                e.consume();
            }
        });
        scene.setOnDragOver(this::onDragOver);
        scene.setOnDragDropped(this::onDragDropped);
        scene.setOnDragExited(e -> welcome.setDragging(false));
        // A magnet copied elsewhere is the commonest way a torrent arrives; say so when the window
        // comes back to the front, once per link, and leave the adding to a keystroke.
        stage.focusedProperty().addListener((o, was, now) -> {
            if (now) {
                offerClipboard();
                refreshWelcomeClipboard();
            }
        });
        stage.setScene(scene);
        // After the menus and the scene: the Keyboard page lists the commands under their menus,
        // and the first pass puts the scene's accelerators in.
        applyKeybindings();
        placeWindow(opening);
        // The live setting, not one captured at startup: the checkbox can change while the window
        // is open. Conditional on a tray having actually appeared, not on the preference alone:
        // hiding a window that leaves no icon behind is how a program becomes unreachable.
        // macOS's own Quit would arrive below as a close request and hide to the tray.
        if (com.torrenta.Os.isMac()) {
            LOG.info("macOS quit handler: " + MacQuit.install(this::quit));
            // About and Settings in the application menu, where a Mac keeps them (ABOUT-01, WIN-15).
            LOG.info("macOS application menu: "
                    + MacAppMenu.install(
                            command("help.about").label(),
                            () -> command("help.about").run().run(),
                            () -> MacAppMenu.title(command("app.settings").label(), chordText("app.settings")),
                            () -> command("app.settings").run().run()));
        }
        stage.setOnCloseRequest(e -> {
            if (!quitting && tray != null && settings.closeToTray()) {
                e.consume();
                hideToTray();
            }
        });
        stage.setOnHidden(e -> {
            if (hiddenToTray) return;
            shutdown();
        });
        // Every way the window leaves or comes back (to the tray and from it, minimised and
        // restored, a second instance's hand-off) goes through these two properties.
        javafx.beans.InvalidationListener onScreen = o -> onScreenChanged();
        stage.showingProperty().addListener(onScreen);
        stage.iconifiedProperty().addListener(onScreen);
        say("status.starting");
        showRates(Engine.Rates.ZERO, 0);
    }

    public void show() {
        // An exception nobody caught is said in the status bar, in red, and kept in the message log
        // (DIAG-04); the trace is the Debug Log's.
        DebugLog.onUncaught(error -> Platform.runLater(() -> say("status.uncaughtError", DebugLog.summary(error))));
        if (startMinimized && settings.tray()) {
            // Never shown until the icon is up: installTray shows the window if none comes, so a
            // start at login can never leave a program with no way back to it.
            hiddenToTray = true;
        } else {
            if (startMinimized) stage.setIconified(true);
            stage.show();
            table.requestFocus();
        }
        checkForUpdatesAfterFirstFrame();
        installTray();
        installBadge();
        installOpenHandlers();
        applyHandlerSetting(false);
        refreshAutostart();
    }

    /** From App, before {@link #show}: the command line's {@code --minimized}. */
    public void startMinimized() {
        startMinimized = true;
    }

    /** Makes the tray icon, and says how soon to ask again when one that failed may still come. */
    interface TrayMaker {
        Trays.Attempt create(Runnable onActivate, Runnable onQuit);

        /** How long to wait before asking again, or empty where no tray will come later. */
        Optional<java.time.Duration> retryEvery();

        TrayMaker SYSTEM = new TrayMaker() {
            @Override
            public Trays.Attempt create(Runnable onActivate, Runnable onQuit) {
                return Trays.create(onActivate, onQuit);
            }

            @Override
            public Optional<java.time.Duration> retryEvery() {
                return Trays.canComeLater() ? Optional.of(TrayStart.RETRY_EVERY) : Optional.empty();
            }
        };
    }

    /** Tests, before {@link #show}: a tray of their own instead of the desktop's. */
    void setTrayMaker(TrayMaker maker) {
        trayMaker = maker;
    }

    /**
     * A start-at-login entry that runs but names another launcher (the app moved, a version in
     * another folder) or the other {@code --minimized} is written again, on a worker; one the person
     * turned off stays off, and a run from source touches nothing.
     */
    private void refreshAutostart() {
        boolean inTray = settings.autostartInTray();
        Thread.ofVirtual().name("autostart-refresh").start(() -> {
            Autostart entry = Autostart.here();
            if (!entry.available()) {
                autostartOutcome = "not installed";
                return;
            }
            boolean wrote = entry.refresh(inTray);
            autostartOutcome = entry.state().name().toLowerCase(java.util.Locale.ROOT)
                    + (wrote ? " (written again)" : "") + " " + entry.where();
            if (wrote) LOG.info("Start-at-login entry written again: " + entry.where());
        });
    }

    /** FX thread, from the Settings page: what turning start at login on or off came to. */
    private void sayAutostart(Autostart.Result result) {
        switch (result) {
            case ON -> say("status.autostart.on", Autostart.here().where());
            case OFF -> say("status.autostart.off");
            case NOT_INSTALLED -> say("status.autostart.cannotFromSource");
            case FAILED -> say("status.autostart.failed");
        }
    }

    public String autostartDescription() {
        return autostartOutcome + " · "
                + (settingsWindowBuilt == null ? "settings not opened" : settingsWindowBuilt.autostartDescription())
                + " · minimized=" + startMinimized + " hiddenToTray=" + hiddenToTray;
    }

    // ---- the desktop: badge, handlers, a second instance ----------------------------------------

    /**
     * Brings the badge up off the FX thread (D-Bus or AWT may block). Nothing happens when the
     * setting is off or one is up; a second attempt that finds one up disposes its own.
     */
    private void installBadge() {
        if (!settings.osBadge() || badge != null) return;
        Thread.ofPlatform().daemon().name("badge-init").start(() -> {
            String os = com.torrenta.Os.name();
            Badges.Attempt attempt = Badges.create(os, Handlers.desktopIdHere());
            Platform.runLater(() -> {
                if (attempt.badge().isEmpty()) {
                    badgeReason = attempt.reason();
                    LOG.info("No badge: " + attempt.reason());
                    return;
                }
                Badge created = attempt.badge().get();
                if (badge != null || !settings.osBadge()) {
                    created.dispose();
                    return;
                }
                badge = created;
                badgeReason = "";
                created.update(badgeState);
                LOG.info("Badge up (" + created.backend() + ")");
            });
        });
    }

    /** FX thread, from the Settings page: the switch was flipped. */
    private void applyBadgeSetting() {
        if (settings.osBadge()) {
            installBadge();
            return;
        }
        Badge current = badge;
        if (current == null) return;
        badge = null;
        current.dispose();
    }

    /** Poll thread: the badge, only when it changed since the last push. */
    private void pushBadge(BadgeState next) {
        if (next.equals(badgeState)) return;
        badgeState = next;
        Badge current = badge;
        if (current != null) current.update(next);
    }

    /** Any thread, idempotent; from App.stop. */
    public void disposeBadge() {
        Badge current = badge;
        badge = null;
        if (current != null) current.dispose();
    }

    /**
     * macOS hands a running application its files and links through AWT's Desktop handlers; on
     * the other platforms they arrive as a second instance's command line instead. Off the FX
     * thread: initialising AWT there, on macOS, is the AppKit contention the headless guard is for.
     */
    private void installOpenHandlers() {
        if (!com.torrenta.Os.isMac()) {
            openHandlers = "none (not macOS)";
            return;
        }
        Thread.ofPlatform().daemon().name("open-handlers").start(() -> {
            String installed = MacHandlers.install(
                    inputs -> Platform.runLater(() -> openFromOutside(inputs, tr("window.origin.desktop"))));
            openHandlers = installed;
            LOG.info("Desktop open handlers: " + installed);
        });
    }

    /**
     * (Re)registers as the handler when the setting is on, on a worker. At start it is quiet
     * unless a command failed (a development run has nothing to register and says so only in the
     * log); from the Settings page the status bar says what happened either way.
     */
    private void applyHandlerSetting(boolean fromSettings) {
        boolean on = settings.osHandler();
        if (!on && !fromSettings) return;
        Thread.ofVirtual().name("handler-registration").start(() -> {
            Handlers.Outcome outcome = Handlers.applyHere(on);
            handlerOutcome = outcome.text();
            if (!fromSettings && (outcome.ok() || outcome.skipped())) {
                LOG.info("Handler registration: " + outcome.text());
                return;
            }
            Platform.runLater(
                    () -> setStatus(outcome.text(), outcome.ok() ? EngineEvent.Level.INFO : EngineEvent.Level.WARNING));
        });
    }

    /**
     * FX thread. What a second instance or the desktop handed over: the window comes to the front
     * first (shown from the tray, un-minimised), then each input takes the usual add path, as a
     * dropped file would, so the Adding settings apply.
     */
    public void openFromOutside(List<String> inputs, String origin) {
        if (hiddenToTray) showFromTray();
        else {
            stage.setIconified(false);
            stage.toFront();
            stage.requestFocus();
        }
        String said = inputs.isEmpty()
                ? tr("status.broughtToFront", origin)
                : tr("status.received", inputs.size(), origin, String.join(", ", inputs));
        log.add(EngineEvent.info(null, "", said));
        setStatus(said);
        inputs.forEach(this::addInput);
    }

    /** Set by App once the lock is held, for the capture hook. */
    public void setInstanceDescription(String text) {
        instanceDescription = text;
    }

    public String instanceDescription() {
        return instanceDescription;
    }

    /** The badge backend that came up, or the reason none did, or "none"; for the capture hook. */
    public String badgeDescription() {
        Badge current = badge;
        if (current != null) return current.backend() + (badgeState.active() ? " " + badgeState.text() : "");
        return badgeReason.isEmpty() ? "none" : badgeReason;
    }

    public String handlerDescription() {
        return handlerOutcome;
    }

    public String openHandlersDescription() {
        return openHandlers;
    }

    // ---- tray -----------------------------------------------------------------------------------

    /**
     * Brings the tray up off the FX thread, because both backends can block on D-Bus or AWT
     * initialisation and neither is worth a stalled first frame. Nothing happens when the setting
     * is off or an icon is already up; a second attempt that finds one up disposes its own.
     */
    private void installTray() {
        if (!settings.tray() || tray != null) return;
        Thread.ofPlatform().daemon().name("tray-init").start(() -> {
            Trays.Attempt attempt =
                    trayMaker.create(() -> Platform.runLater(this::showFromTray), () -> Platform.runLater(this::quit));
            Platform.runLater(() -> {
                if (attempt.tray().isEmpty()) {
                    trayFailures++;
                    Optional<java.time.Duration> again = trayMaker.retryEvery();
                    if (!quitting && TrayStart.tryAgain(hiddenToTray, again.isPresent(), trayFailures)) {
                        // A login start can beat the desktop's tray: ask again, still hidden.
                        javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(
                                javafx.util.Duration.millis(again.get().toMillis()));
                        wait.setOnFinished(e -> installTray());
                        wait.play();
                        return;
                    }
                    trayReason = attempt.reason();
                    // A start behind the icon with no icon: minimised after all, never a full
                    // window the person asked not to see, never a process with no way back.
                    if (hiddenToTray) comeUpMinimized();
                    // Silence here is the bug a person actually hits: the setting is on, the box
                    // says so, and closing still quits, because no tray ever appeared.
                    say("status.noTray", attempt.reason(), AppInfo.NAME);
                    return;
                }
                TorrentaTray created = attempt.tray().get();
                if (tray != null || !settings.tray()) {
                    created.dispose();
                    return;
                }
                tray = created;
                trayReason = "";
                // Without this, hiding the last window ends the JavaFX runtime, which calls
                // App.stop, which ends the process: closing to the tray would quit no matter what
                // the close handler did. Set only once a tray really exists, for the reason above.
                Platform.setImplicitExit(false);
                created.update(trayStatus.display(), trayStatus.line());
                LOG.info("Tray icon up (" + created.backend() + ")");
            });
        });
    }

    /** FX thread, from the Settings page: the switch was flipped, bring the icon up or take it down. */
    private void applyTraySetting() {
        if (settings.tray()) {
            installTray();
            return;
        }
        TorrentaTray current = tray;
        if (current == null) return;
        tray = null;
        current.dispose();
        Platform.setImplicitExit(true);
        // A window hidden behind an icon that has just gone would be unreachable.
        if (hiddenToTray) showFromTray();
    }

    /** Poll thread: the icon and its line, only when they changed since the last push. */
    private void pushTray(TrayStatus next) {
        if (next.equals(trayStatus)) return;
        trayStatus = next;
        TorrentaTray current = tray;
        if (current != null) current.update(next.display(), next.line());
    }

    // ---- the window's place ---------------------------------------------------------------------

    /**
     * Where the window opens: the saved bounds if a screen still shows them, else a first window
     * as wide as the sidebar and the default columns need, so the list opens without a
     * horizontal scrollbar.
     */
    private WindowGeometry.Bounds openingBounds() {
        List<WindowGeometry.Bounds> screens = javafx.stage.Screen.getScreens().stream()
                .map(sc -> bounds(sc.getVisualBounds()))
                .toList();
        WindowGeometry.Bounds primary = bounds(javafx.stage.Screen.getPrimary().getVisualBounds());
        double columns = table.getVisibleLeafColumns().stream()
                .mapToDouble(TableColumn::getPrefWidth)
                .sum();
        double side = settings.sidebar() ? sidebar.prefWidth(-1) : 0;
        return WindowGeometry.choose(
                WindowGeometry.parse(settings.windowBounds()),
                screens,
                primary,
                side + columns + WindowGeometry.LIST_CHROME,
                WindowGeometry.FIRST_RUN_HEIGHT);
    }

    private static WindowGeometry.Bounds bounds(javafx.geometry.Rectangle2D r) {
        return new WindowGeometry.Bounds(r.getMinX(), r.getMinY(), r.getWidth(), r.getHeight());
    }

    /**
     * Puts the stage where {@link #openingBounds} said, maximised if it was, and keeps the normal
     * bounds as they change. A maximise can move and resize the stage a pulse before it says it is
     * maximised, so a change is taken as the normal bounds only once it has held for a moment.
     */
    private void placeWindow(WindowGeometry.Bounds at) {
        stage.setX(at.x());
        stage.setY(at.y());
        stage.setWidth(at.width());
        stage.setHeight(at.height());
        normalBounds = at;
        if (settings.windowMaximized()) stage.setMaximized(true);
        javafx.animation.PauseTransition settle =
                new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
        settle.setOnFinished(e -> {
            if (stage.isShowing() && !stage.isMaximized() && !stage.isIconified() && !stage.isFullScreen())
                normalBounds = stageBounds();
        });
        javafx.beans.InvalidationListener moved = o -> settle.playFromStart();
        stage.xProperty().addListener(moved);
        stage.yProperty().addListener(moved);
        stage.widthProperty().addListener(moved);
        stage.heightProperty().addListener(moved);
        stage.maximizedProperty().addListener(moved);
    }

    private WindowGeometry.Bounds stageBounds() {
        return new WindowGeometry.Bounds(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    /**
     * Saves where the window is, for the next start: on close, on a hide to the tray, and from
     * App.stop for any way out that skips both. The bounds as they are when the window is
     * plainly open, else the last normal ones.
     */
    public void rememberWindow() {
        // App.stop's way out may skip the hide that saves the divider: a drag just ended is kept.
        if (dividerSettle.getStatus() == javafx.animation.Animation.Status.RUNNING) rememberDivider();
        boolean maximized = stage.isMaximized();
        WindowGeometry.Bounds normal = maximized || stage.isIconified() || stage.isFullScreen() || normalBounds == null
                ? normalBounds
                : stageBounds();
        if (normal == null || normal.width() < WindowGeometry.MIN_WIDTH || normal.height() < WindowGeometry.MIN_HEIGHT)
            return;
        settings.setWindow(WindowGeometry.format(normal), maximized);
        settings.saveLater();
    }

    /** The stage's bounds and state, and what is stored, for the capture hook. */
    private String windowLine() {
        return WindowGeometry.format(stageBounds()) + " maximized=" + stage.isMaximized() + " saved="
                + settings.windowBounds() + (settings.windowMaximized() ? " (maximized)" : "")
                + " hScroll=" + horizontalScrollbarShowing();
    }

    /** Whether the list's horizontal scrollbar shows: the first-run width is meant to avoid it. */
    private boolean horizontalScrollbarShowing() {
        for (javafx.scene.Node n : table.lookupAll(".scroll-bar")) {
            if (n instanceof javafx.scene.control.ScrollBar bar
                    && bar.getOrientation() == javafx.geometry.Orientation.HORIZONTAL
                    && bar.isVisible()) return true;
        }
        return false;
    }

    private void hideToTray() {
        rememberDivider();
        rememberWindow();
        hiddenToTray = true;
        stage.hide();
    }

    /** A start behind the tray icon that found none: on the taskbar or dock, minimised. */
    private void comeUpMinimized() {
        hiddenToTray = false;
        stage.setIconified(true);
        stage.show();
    }

    private void showFromTray() {
        hiddenToTray = false;
        stage.show();
        stage.setIconified(false);
        stage.toFront();
        table.requestFocus();
    }

    /** How long a quit waits for the dialogs it closed (or a file chooser) to give their loops back. */
    private static final int QUIT_WAIT_MS = 100;

    private static final int QUIT_WAITS = 100;

    /**
     * Ends the program: from the File menu, the tray menu, the system's Quit, or a close with no
     * tray to close to. Platform.exit is needed outright once implicit exit is off; before that it
     * is harmless. A modal dialog open at the time (the tray's Quit while the Add dialog asks)
     * runs a nested event loop, and leaving from inside one is how the toolkit aborted the JVM:
     * so the dialogs are cancelled first and the quit carries on once their loops have unwound,
     * a native file chooser's included, which only the person can close.
     */
    private void quit() {
        quit(0);
    }

    private void quit(int waited) {
        quitting = true;
        hiddenToTray = false;
        if (Platform.isNestedLoopRunning() && waited < QUIT_WAITS) {
            closeDialogs();
            javafx.animation.PauseTransition again =
                    new javafx.animation.PauseTransition(javafx.util.Duration.millis(QUIT_WAIT_MS));
            again.setOnFinished(e -> quit(waited + 1));
            again.play();
            return;
        }
        if (System.getProperty("torrenta.capture") != null)
            System.out.println("capture: quit=after " + waited + " waits, nested=" + Platform.isNestedLoopRunning());
        if (stage.isShowing()) stage.close(); // onHidden tears down
        else shutdown();
        Platform.exit();
    }

    /** What the theme follower tells, kept so the window can take it back at shutdown. */
    private final Runnable followTheme = this::applyAppearance;

    /** Once: what the window owns, before the engine is stopped behind it. */
    private void shutdown() {
        if (shutDown) return;
        shutDown = true;
        rememberDivider();
        rememberWindow();
        // What outlives the window lets go of it (PERF-13): the settings, which are App's; the
        // labels and session; the theme follower and the crash echo, which are the process's.
        settings.setOnSaved(null);
        labels.setOnChanged(null);
        session.setWindowInFront(() -> false);
        Theme.stopFollowing(followTheme);
        DebugLog.onUncaught(null);
        log.removeLogBridge();
        session.close();
        webApi.close();
        updates.shutdown();
        sync.shutdown();
    }

    /**
     * The Settings window, built and wired the first time anything opens it (PERF-14): the first
     * frame does not wait for its pages. FX thread.
     */
    /** The Settings window, built if it was not: the test's. */
    SettingsWindow settingsWindowForTest() {
        return settingsWindow();
    }

    private SettingsWindow settingsWindow() {
        SettingsWindow built = settingsWindowBuilt;
        if (built != null) return built;
        SettingsWindow sw = new SettingsWindow(settings);
        sw.setOnShowDebugLog(this::showDebugLog);
        sw.setOnEngineSettingsChanged(this::applyEngineSettings);
        sw.setLabels(labels, new LabelsHost());
        sw.setOnIpFilterChanged(this::refreshIpFilter, this::ipFilterStatusText);
        sw.setOnAppearanceChanged(this::applyAppearance);
        // The page's switch is the saved one; set there, it takes over from --simple as a toggle does.
        sw.setOnSimpleChanged(() -> {
            simpleForSession = false;
            applySimple();
        });
        sw.setOnTrayChanged(this::applyTraySetting);
        sw.setOnHandlerChanged(() -> applyHandlerSetting(true));
        sw.setOnBadgeChanged(this::applyBadgeSetting);
        sw.setOnAutostartChanged(this::sayAutostart);
        sw.setProfiles(profiles, new ProfilesHost());
        sw.setWatchFolders(watchStore, new WatchHost());
        sw.setSearchProviders(searchStore, () -> {
            searchPane.reloadProviders();
            // The servers and the definition files travel with the settings.
            if (sync != null) sync.markDirty();
        });
        sw.setSearchDefinitions(
                definitionStore,
                () -> opener.accept(definitionStore.dir().toUri().toString()));
        sw.setRss(rss);
        sw.setOnTestNotification(session::testNotification);
        sw.setSync(sync);
        sw.setRemoteAccess(webApi::status, this::applyRemoteAccess);
        sw.setKeyboard(this::keyboardCommands, this::applyKeybindings);
        Engine.Capabilities caps = capabilities;
        if (caps != null) sw.applyCapabilities(caps);
        sw.showRemoteStatus(webApi.status());
        settingsWindowBuilt = sw;
        return sw;
    }

    /** Which side windows exist yet, as "settings,log,stats" for those built: the test's. */
    String sideWindowsBuilt() {
        List<String> built = new ArrayList<>();
        if (settingsWindowBuilt != null) built.add("settings");
        if (logWindowBuilt != null) built.add("log");
        if (statsWindowBuilt != null) built.add("stats");
        return String.join(",", built);
    }

    /** Whether the Settings window is open; builds nothing. */
    private boolean settingsShowing() {
        SettingsWindow built = settingsWindowBuilt;
        return built != null && built.isShowing();
    }

    /** Runs {@code then} on the Settings window if it has been built: a refresh of what is not there is nothing. */
    private void ifSettingsBuilt(java.util.function.Consumer<SettingsWindow> then) {
        SettingsWindow built = settingsWindowBuilt;
        if (built != null) then.accept(built);
    }

    /** The Event Log window, built the first time it opens (PERF-14). */
    private LogWindow logWindow() {
        LogWindow built = logWindowBuilt;
        if (built == null) {
            built = new LogWindow(stage, log);
            logWindowBuilt = built;
        }
        return built;
    }

    private boolean logShowing() {
        LogWindow built = logWindowBuilt;
        return built != null && built.isShowing();
    }

    /** The Statistics window, built the first time it opens (PERF-14). */
    private StatisticsWindow statsWindow() {
        StatisticsWindow built = statsWindowBuilt;
        if (built == null) {
            built = new StatisticsWindow(stage, settings.statsWindowSeconds(), this::rememberStatsWindow);
            built.showingProperty().addListener((o, was, now) -> statsWanted = now);
            statsWindowBuilt = built;
        }
        return built;
    }

    private void ifStatsBuilt(java.util.function.Consumer<StatisticsWindow> then) {
        StatisticsWindow built = statsWindowBuilt;
        if (built != null) then.accept(built);
    }

    private boolean statsShowing() {
        StatisticsWindow built = statsWindowBuilt;
        return built != null && built.isShowing();
    }

    /** FX thread: a remote client changed the settings; an open Settings window shows them. */
    private void showRemoteSettings() {
        if (settingsShowing()) settingsWindow().reloadFromSettings();
    }

    /**
     * Remote access brought in line with the settings, on a worker (it binds a socket, and an
     * HTTPS file is read); the log hears a change of state, {@code then} the status on the FX thread.
     */
    private void applyRemoteAccess(java.util.function.Consumer<WebApiService.Status> then) {
        WebApiConfig config = settings.webApi();
        Thread.ofVirtual().name("webapi-configure").start(() -> {
            WebApiService.Status before = webApi.status();
            WebApiService.Status after = webApi.configure(config);
            Platform.runLater(() -> {
                if (!after.equals(before)
                        && (after.state() != WebApiService.State.OFF || before.state() != WebApiService.State.OFF)) {
                    EngineEvent.Level level = after.state() == WebApiService.State.FAILED
                            ? EngineEvent.Level.WARNING
                            : EngineEvent.Level.INFO;
                    log.add(EngineEvent.session(level, after.text()));
                }
                then.accept(after);
            });
        });
    }

    /** Any thread, idempotent; from App.stop, after the engine. */
    public void disposeTray() {
        TorrentaTray current = tray;
        tray = null;
        if (current != null) current.dispose();
    }

    /** The backend that came up, or the reason none did, or "none"; read by the development capture. */
    public String trayDescription() {
        TorrentaTray current = tray;
        if (current != null) return current.backend();
        return trayReason.isEmpty() ? "none" : trayReason;
    }

    /** The icon's line as last pushed; read by the development capture. */
    public String trayLine() {
        return trayStatus.line();
    }

    /** The status bar's network entries as shown; read by the development capture. */
    /** The status bar's alternative-speed toggle and View's check item, for the capture hook. */
    public String altSpeedText() {
        return "\"" + altSpeedToggle.getText() + "\" checked=" + (altSpeedItem != null && altSpeedItem.isSelected());
    }

    public String networkStatusText() {
        String dot = portDot.getStyleClass().stream()
                .filter(c -> c.startsWith("port-") && !c.equals("port-dot"))
                .findFirst()
                .orElse("none");
        return "port=\"" + (portStatus.isVisible() ? portStatus.getText() : "") + "\" dot=" + dot + " dht=\""
                + (dhtStatus.isVisible() ? dhtStatus.getText() : "") + "\" free=\""
                + (freeStatus.isVisible() ? freeStatus.getText() : "") + "\" low="
                + freeStatus.getStyleClass().contains("free-low") + " portTip=\""
                + (portStatus.isVisible() ? portTip.getText().replace("\n", " / ") : "") + "\" leak=\""
                + (leakPill.isVisible() ? leakPill.getText() : "") + "\" leakCard=\""
                + (leakPill.isVisible() ? leakCard.textForCapture() : "") + "\"";
    }

    /**
     * Each shown status-bar entry as {@code name=width/needed} (an entry narrower than it needs is
     * elided), then the bar's right edge against the window's, for the capture hook.
     */
    private String statusBarFit() {
        StringBuilder out = new StringBuilder();
        java.util.Map<String, Region> named = new java.util.LinkedHashMap<>();
        named.put("port", portStatus);
        named.put("dht", dhtStatus);
        named.put("message", status);
        // Each rate is a box of the number and its sparkline.
        named.put("down", (Region) downRate.getParent());
        named.put("up", (Region) upRate.getParent());
        named.put("alt", altSpeedToggle);
        named.put("free", freeStatus);
        named.put("update", updateBadge);
        named.put("sync", syncBadge);
        named.put("errors", errorBadge);
        named.forEach((name, r) -> {
            if (r == null || !r.isVisible() || !r.isManaged()) return;
            out.append(name)
                    .append('=')
                    .append(Math.round(r.getWidth()))
                    .append('/')
                    .append(Math.round(r.prefWidth(-1)))
                    .append(' ');
        });
        double right = statusBar.localToScene(statusBar.getLayoutBounds()).getMaxX();
        return out.append("barRight=")
                .append(Math.round(right))
                .append(" window=")
                .append(Math.round(stage.getScene().getWidth()))
                .toString();
    }

    /** The status bar's text; read by the development capture. */
    public String statusText() {
        return status.getText();
    }

    /** The engine's description once it is up, else empty; read by the development capture. */
    public String engineDescription() {
        return engineDescription;
    }

    /** What to photograph: the open Add dialog if there is one, else a window of ours, else the window. */
    public javafx.scene.Scene captureScene() {
        if (currentDialog != null && currentDialog.isShowing()) return currentDialog.scene();
        if (createDialog != null && createDialog.isShowing()) return createDialog.scene();
        if (limitsDialog != null && limitsDialog.isShowing()) return limitsDialog.scene();
        if (tagsDialog != null && tagsDialog.isShowing()) return tagsDialog.scene();
        if (locationDialog != null && locationDialog.isShowing()) return locationDialog.scene();
        if (linkDialog != null && linkDialog.isShowing()) return linkDialog.scene();
        if (importDialog != null && importDialog.isShowing()) return importDialog.scene();
        if (promptDialog != null && promptDialog.isShowing())
            return promptDialog.getDialogPane().getScene();
        if (aboutDialog != null && aboutDialog.isShowing())
            return aboutDialog.getDialogPane().getScene();
        if (rssPane != null && rssPane.dialogScene() != null) return rssPane.dialogScene();
        SettingsWindow built = settingsWindowBuilt;
        if (built != null && built.dialogScene() != null) return built.dialogScene();
        if (settingsShowing()) return settingsWindow().scene();
        if (statsShowing()) return statsWindow().scene();
        if (logShowing()) return logWindow().scene();
        javafx.stage.PopupWindow popup = shownPopup();
        if (popup != null) return popup.getScene();
        if (reportWindow != null && reportWindow.isShowing()) return reportWindow.scene();
        if (debugLogWindow != null && debugLogWindow.isShowing()) return debugLogWindow.scene();
        // A question asked over the window (RemoveConfirm's), which nothing above holds.
        for (javafx.stage.Window w : javafx.stage.Window.getWindows()) {
            if (w instanceof Stage s
                    && s != stage
                    && s.isShowing()
                    && s.getOwner() == stage
                    && s.getModality() != javafx.stage.Modality.NONE) return s.getScene();
        }
        return stage.getScene();
    }

    /**
     * The menu or context menu open now, or null: a popup is its own window, so its own scene. The
     * last one showing, since a submenu is a second context menu opened after its parent.
     */
    private static javafx.stage.@Nullable PopupWindow shownPopup() {
        ContextMenu last = null;
        for (javafx.stage.Window w : javafx.stage.Window.getWindows()) {
            if (w instanceof ContextMenu c && c.isShowing()) last = c;
        }
        return last;
    }

    /**
     * The open menu's items for the capture hook, top to bottom: the text, {@code [icon]} when
     * one is set, {@code ---} for a separator, {@code >} before a submenu.
     */
    /** The Settings window's rows, every page's, while it shows: the test's. */
    String settingsRowsForTest() {
        return settingsShowing() ? String.valueOf(settingsWindow().visibleRowsForCapture()) : "";
    }

    /** The Settings window's query and page while it shows, else empty: the test's. */
    /** The Settings window's rows as "PAGE title", once it is built: the test's (SET-06). */
    List<String> settingsRowTitlesForTest() {
        SettingsWindow sw = settingsWindowBuilt;
        return sw == null ? List.of() : sw.rowTitlesForTest();
    }

    String settingsStateForTest() {
        return settingsShowing() ? settingsWindow().searchStateForCapture() : "";
    }

    public List<String> menuLines() {
        if (!(shownPopup() instanceof ContextMenu menu)) return List.of();
        List<String> lines = new ArrayList<>();
        for (MenuItem item : menu.getItems()) {
            // A hidden separator is one the menu does not draw (MenuSeparators).
            if (!item.isVisible()) continue;
            if (item instanceof SeparatorMenuItem) {
                lines.add("---");
                continue;
            }
            String line = (item instanceof Menu ? "> " : "") + MenuRow.titleOf(item);
            if (MenuRow.hasIcon(item)) line += " [icon]";
            String chordShown = MenuRow.chordOf(item);
            if (!(item instanceof Menu) && !chordShown.isEmpty()) line += " {" + chordShown + "}";
            lines.add(line);
            // A submenu's items, indented, so a shot of the parent still says what it holds.
            if (item instanceof Menu sub) {
                for (MenuItem child : sub.getItems()) {
                    if (child instanceof SeparatorMenuItem || !child.isVisible()) continue;
                    lines.add("    " + MenuRow.titleOf(child) + (MenuRow.hasIcon(child) ? " [icon]" : ""));
                }
            }
        }
        return lines;
    }

    /** Dismisses an open Add dialog, so the capture hook can exit outside its nested event loop. */
    public void closeDialogsForCapture() {
        closeDialogs();
    }

    /**
     * Every modal window cancelled, each through its own cancel where it has one (so an Add
     * dialog's metadata fetch ends with it), the rest hidden, which returns their showAndWait.
     */
    private void closeDialogs() {
        if (currentDialog != null && currentDialog.isShowing()) currentDialog.cancel();
        if (createDialog != null && createDialog.isShowing()) createDialog.close();
        if (limitsDialog != null && limitsDialog.isShowing()) limitsDialog.cancel();
        if (tagsDialog != null && tagsDialog.isShowing()) tagsDialog.cancel();
        if (locationDialog != null && locationDialog.isShowing()) locationDialog.cancel();
        linksWaiting.clear(); // or the next one opens as this one closes
        if (linkDialog != null && linkDialog.isShowing()) linkDialog.cancel();
        if (importDialog != null && importDialog.isShowing()) importDialog.cancel();
        if (promptDialog != null && promptDialog.isShowing()) promptDialog.close();
        if (aboutDialog != null && aboutDialog.isShowing()) aboutDialog.close();
        if (rssPane != null) rssPane.closeDialog();
        ifSettingsBuilt(SettingsWindow::closeDialogsForCapture);
        for (javafx.stage.Window w : List.copyOf(javafx.stage.Window.getWindows())) {
            if (w != stage && w.isShowing() && w instanceof Stage s && s.getModality() != javafx.stage.Modality.NONE)
                s.hide();
        }
    }

    /**
     * Printed after the shot, when a dialog opened on a pulse after the action has had its say:
     * the RSS rule dialog's title, its Matches list and its problem line.
     */
    public List<String> lateLinesForCapture() {
        List<String> out = new ArrayList<>();
        if (settingsShowing()) out.add("sync=" + settingsWindow().syncStateForCapture());
        out.add("statusbar-fit=" + statusBarFit());
        out.add("window=" + windowLine());
        // After the shot, so a drag's debounced save has had its moment.
        if (!split.getDividers().isEmpty())
            out.add("divider=" + String.format(java.util.Locale.ROOT, "%.3f", split.getDividerPositions()[0])
                    + " saved=" + settings.get(dividerKey(detailPlace), "") + " saves=" + dividerSaves);
        // Every other window showing: is its footer in view?
        for (javafx.stage.Window w : javafx.stage.Window.getWindows()) {
            if (w == stage || !w.isShowing() || !(w instanceof Stage s) || s.getScene() == null) continue;
            out.add("dialog-fit=" + s.getTitle() + " | " + DialogFit.describe(s.getScene()));
        }
        if (createDialog != null && createDialog.isShowing()) {
            out.add("dialog=" + createDialog.title());
            out.addAll(createDialog.linesForCapture());
        }
        if (locationDialog != null && locationDialog.isShowing()) {
            out.add("dialog=" + locationDialog.title());
            out.add("location-hint=" + locationDialog.hint());
        }
        if (linkDialog != null && linkDialog.isShowing()) {
            out.add("dialog=" + linkDialog.title());
            out.add("link-dialog=" + linkDialog.describe());
        }
        if (importDialog != null && importDialog.isShowing()) {
            out.add("dialog=" + importDialog.title());
            out.addAll(importDialog.linesForCapture());
        }
        // After the shot: the window and the tab have had their ticks by then.
        // After the shot: the report is read and redacted on a worker, which has finished by then.
        if (reportWindow != null && reportWindow.isShowing()) {
            out.add("report=" + reportWindow.summaryForCapture());
            for (String line : reportWindow.textForCapture().lines().limit(60).toList()) out.add("report-line=" + line);
        }
        if (statsShowing()) {
            out.add("stats=" + statsWindow().summaryForCapture());
            out.add("stats-graph=" + statsWindow().graph().summaryForCapture());
        }
        if (detailWanted && detail.activeTab().equals("speed")) out.add("speed-tab=" + detail.speedSummaryForCapture());
        if (detailWanted && detail.activeTab().equals("trackers"))
            out.add("web-seeds=" + detail.webSeedLineForCapture());
        if (detailWanted && detail.activeTab().equals("files"))
            for (String line : detail.fileLinesForCapture()) out.add("file=" + line);
        if (detailWanted && detail.activeTab().equals("overview"))
            for (String line : detail.overviewLines()) out.add("overview-" + line);
        out.add("status-bar=" + statusBarForCapture());
        out.add("simple=" + simpleForCapture());
        out.add("table=" + tableLineForCapture());
        out.add("columns=" + columnsForCapture());
        SettingsWindow sw = settingsWindowBuilt;
        if (sw != null && !sw.profileDialogStatusForCapture().isEmpty()) {
            out.add("dialog=" + sw.dialogTitle());
            out.add("profile-test=" + sw.profileDialogStatusForCapture());
        }
        if (sw != null && !sw.ruleMatchesForCapture().isEmpty()) {
            out.add("dialog=" + sw.dialogTitle());
            out.add("rule-matches=" + sw.ruleMatchesForCapture());
            out.add("rule-problem=" + sw.ruleProblemForCapture());
        }
        return out;
    }

    /**
     * The list as the ticks left it: the sort, the shown rows' names in order with {@code *} on
     * the selected ones, and the focused row's name.
     */
    private String tableLineForCapture() {
        String sort = table.getSortOrder().stream()
                .map(c -> c.getId() + (c.getSortType() == TableColumn.SortType.DESCENDING ? ":desc" : ""))
                .collect(java.util.stream.Collectors.joining("+"));
        var selected = table.getSelectionModel().getSelectedItems();
        String shown = table.getItems().stream()
                .map(r -> (selected.contains(r) ? "*" : "") + r.torrent().name())
                .collect(java.util.stream.Collectors.joining(","));
        TorrentRow focused = table.getFocusModel().getFocusedItem();
        return "sort:" + (sort.isEmpty() ? "none" : sort) + " shown="
                + table.getItems().size() + " rows=" + shown + " focus="
                + (focused == null ? "none" : focused.torrent().name());
    }

    /** The columns showing, for the capture hook: the rows, the key they are kept under, the shown ids. */
    private String columnsForCapture() {
        String shown = table.getColumns().stream()
                .filter(TableColumn::isVisible)
                .map(TableColumn::getId)
                .collect(java.util.stream.Collectors.joining(","));
        return density.id() + " key=" + columnsKey + " shown=" + shown;
    }

    /** The log's lines, oldest first, for the capture hook: what a screenshot cannot show. */
    public List<String> eventLines() {
        return log.events().stream()
                .map(e -> LogWindow.levelLabel(e.level()) + " " + e.text())
                .toList();
    }

    /**
     * Drives the window from the capture hook, by name: {@code close-window} (the quit path a
     * person takes, where the hook itself exits through Platform.exit), {@code close-request},
     * {@code iconify}, {@code deiconify}, {@code tray-show} (the tray icon's activation), {@code
     * select-all}, {@code palette},
     * {@code palette:<query>}, {@code sidebar:<filter>} (as {@link SidebarFilter#parse} reads it),
     * {@code sidebar-keys:<KEY+KEY+…>} (focus the sidebar and press them),
     * {@code sidebar-click:<section>} (a click on a heading folds it), {@code sidebar-drag:<px>}
     * (the edge facing the list dragged that far; a {@code sidebar-width=} line),
     * {@code divider-drag:<fraction>} (the detail pane's divider walked there a step at a time, as
     * a drag moves it; a {@code divider=} line with what is saved and how many saves it took),
     * {@code dialog-category:<name>} on an open Add dialog, or a command id. Prints what a
     * screenshot cannot show.
     */
    public void runForCapture(String action) {
        if (action.equals("close-window")) {
            stage.close();
        } else if (action.startsWith("window:")) {
            // window:<width>x<height>+<x>+<y>, or window:maximize
            String spec = action.substring("window:".length());
            if (spec.equals("maximize")) stage.setMaximized(true);
            else {
                String[] p = spec.split("[x+]");
                stage.setMaximized(false);
                stage.setWidth(Double.parseDouble(p[0]));
                stage.setHeight(Double.parseDouble(p[1]));
                stage.setX(Double.parseDouble(p[2]));
                stage.setY(Double.parseDouble(p[3]));
            }
        } else if (action.equals("iconify") || action.equals("deiconify")) {
            stage.setIconified(action.equals("iconify"));
        } else if (action.equals("tray-show")) {
            // What the tray icon's activation runs.
            showFromTray();
        } else if (action.equals("close-request")) {
            // What the title bar's button sends: the close-to-tray rule runs, stage.close() skips it.
            stage.fireEvent(new javafx.stage.WindowEvent(stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
        } else if (action.equals("select-all")) {
            table.getSelectionModel().selectAll();
        } else if (action.equals("event-log")) {
            logWindow().show();
        } else if (action.equals("stats")) {
            statsWindow().show();
        } else if (action.equals("leak-card")) {
            leakCard.show();
        } else if (action.equals("leak-check")) {
            exitCheckWanted = true;
        } else if (action.equals("message-log")) {
            messagePopup.show();
        } else if (action.startsWith("message-log:")) {
            messagePopup.show();
            messagePopup.setFilterForCapture(action.substring("message-log:".length()));
        } else if (action.equals("debug-log")) {
            showDebugLog();
        } else if (action.equals("debug-log-menu")) {
            showDebugLog();
            debugLogWindow().showMenuForCapture();
        } else if (action.startsWith("debug-log-find:")) {
            // The Debug Log's find bar, opened as Shortcut+F opens it, the query typed (~ a space).
            showDebugLog();
            DebugLogWindow w = debugLogWindow;
            if (w != null) {
                w.findBar().openOrNext();
                w.findBar()
                        .field()
                        .setText(action.substring("debug-log-find:".length()).replace('~', ' '));
            }
        } else if (action.equals("debug-log-find-state")) {
            // After a wait: the count once the search has landed, which the lines printed at the
            // actions' time are too early for.
            DebugLogWindow w = debugLogWindow;
            if (w != null)
                System.out.println(
                        "capture: debug-log-find=\"" + w.findBar().field().getText() + "\" count=\""
                                + w.findBar().countText() + "\" selected=\"" + w.selectedText() + "\"");
        } else if (action.startsWith("log-filter:")) {
            logWindow().show();
            logWindow()
                    .filter()
                    .setText(action.substring("log-filter:".length()).replace('~', ' '));
        } else if (action.startsWith("detail-log-filter:")) {
            detail.logFilter()
                    .setText(action.substring("detail-log-filter:".length()).replace('~', ' '));
        } else if (action.startsWith("welcome-clipboard:")) {
            // The card as it would read with this on the clipboard, without touching the real one.
            welcome.showClipboard(action.substring("welcome-clipboard:".length()));
        } else if (action.equals("settings")) {
            settingsWindow().show(stage);
        } else if (action.startsWith("settings-page:")) {
            settingsWindow().show(stage);
            settingsWindow().selectPageForCapture(action.substring("settings-page:".length()));
        } else if (action.startsWith("settings:")) {
            settingsWindow().show(stage);
            settingsWindow().searchForCapture(action.substring("settings:".length()));
        } else if (action.startsWith("settings-keys:")) {
            // Chords pressed into the Keyboard page's rows: settings-keys:recheck:Shortcut+K|Shortcut+K;limits:BS.
            settingsWindow().show(stage);
            settingsWindow().selectPageForCapture("KEYBOARD");
            System.out.println("capture: keys-pressed="
                    + settingsWindow().pressKeysForCapture(action.substring("settings-keys:".length())));
        } else if (action.startsWith("settings-key:")) {
            // A key in the open Settings window, where its focus is (settings-key:ESCAPE).
            settingsWindow().keyForCapture(KeyCode.valueOf(action.substring("settings-key:".length())));
        } else if (action.equals("settings-close")) {
            settingsWindow().hideForCapture();
        } else if (action.startsWith("settings-layout:")) {
            // settings-layout:<sidebar>/<detail>, e.g. right/hidden: the General page's two rows.
            String[] ids = action.substring("settings-layout:".length()).split("/", 2);
            settingsWindow().show(stage);
            settingsWindow().chooseLayoutForCapture(ids[0], ids.length > 1 ? ids[1] : "");
            settingsWindow().hideForCapture();
        } else if (action.startsWith("settings-keymap:")) {
            // settings-keymap:<cua|emacs|intellij|vscode|sublime>: the Keyboard page's keymap, as a pick.
            settingsWindow().show(stage);
            settingsWindow().keymapForCapture(action.substring("settings-keymap:".length()));
        } else if (action.startsWith("settings-profile-add")) {
            // settings-profile-add, settings-profile-add:<url>; the Add Profile dialog, URL filled in
            settingsWindow().show(stage);
            int colon = action.indexOf(':');
            settingsWindow().openProfileDialogForCapture(colon < 0 ? "" : action.substring(colon + 1), false);
        } else if (action.startsWith("settings-profile-dialog-test:")) {
            settingsWindow().show(stage);
            settingsWindow()
                    .openProfileDialogForCapture(action.substring("settings-profile-dialog-test:".length()), true);
        } else if (action.startsWith("switch-profile:")) {
            // The profile by id, switched in place, as the Settings page's Switch now does.
            profiles.byId(action.substring("switch-profile:".length())).ifPresent(this::switchProfile);
        } else if (action.equals("settings-watch-add")) {
            settingsWindow().show(stage);
            settingsWindow().openWatchDialogForCapture();
        } else if (action.startsWith("settings-search-add")) {
            // settings-search-add, settings-search-add:<url>, settings-search-test:<url> (Test pressed)
            settingsWindow().show(stage);
            int colon = action.indexOf(':');
            settingsWindow().openSearchDialogForCapture(colon < 0 ? "" : action.substring(colon + 1), false);
        } else if (action.startsWith("settings-search-dialog-test:")) {
            settingsWindow().show(stage);
            settingsWindow()
                    .openSearchDialogForCapture(action.substring("settings-search-dialog-test:".length()), true);
        } else if (action.equals("settings-search-test")) {
            settingsWindow().show(stage);
            settingsWindow().testSearchProviderForCapture();
        } else if (action.startsWith("settings-sync-switch:")) {
            // settings-sync-switch:on|off: the Sync page's switch, as a click.
            settingsWindow().show(stage);
            settingsWindow().syncSwitchForCapture(action.endsWith(":on"));
        } else if (action.startsWith("settings-autostart:")) {
            // settings-autostart:on|off|tray|window: General's start-at-login box, or its tray box, as a click.
            settingsWindow().show(stage);
            settingsWindow().autostartForCapture(action.substring("settings-autostart:".length()));
        } else if (action.startsWith("settings-sync-url:")) {
            // settings-sync-url:<url>: typed into the Sync page's field, then Enter.
            settingsWindow().show(stage);
            settingsWindow().syncUrlForCapture(action.substring("settings-sync-url:".length()));
        } else if (action.startsWith("settings-sync-create:")) {
            // settings-sync-create:<name>: Create on GitHub pressed, the name typed, OK pressed.
            settingsWindow().show(stage);
            settingsWindow().createSyncRepositoryForCapture(action.substring("settings-sync-create:".length()));
        } else if (action.equals("settings-definitions-reload")) {
            settingsWindow().show(stage);
            settingsWindow().reloadDefinitionsForCapture();
        } else if (action.startsWith("settings-definitions-export:")) {
            // The Search page's Export to zip, past its native chooser.
            settingsWindow().show(stage);
            settingsWindow().exportDefinitions(Path.of(action.substring("settings-definitions-export:".length())));
        } else if (action.startsWith("view:")) {
            ViewSwitch.parse(action.substring("view:".length()))
                    .ifPresentOrElse(this::show, () -> System.err.println("capture: no view " + action));
        } else if (action.equals("rss")) {
            showRss();
        } else if (action.startsWith("rss:")) {
            // rss:<url>: the feed added through the service, as the dialog would, and refreshed.
            showRss();
            try {
                rss.addFeed(Feed.of(action.substring("rss:".length()), "", 0));
            } catch (IOException e) {
                System.err.println("capture: could not add the feed: " + e.getMessage());
            }
        } else if (action.startsWith("rss-dialog")) {
            // rss-dialog, rss-dialog:<url>: the Add Feed dialog from the tab, the URL typed in.
            showRss();
            int colon = action.indexOf(':');
            rssPane.openDialogForCapture(colon < 0 ? "" : action.substring(colon + 1));
        } else if (action.startsWith("rss-feed:")) {
            showRss();
            rssPane.selectFeedForCapture(action.substring("rss-feed:".length()));
        } else if (action.startsWith("rss-keys:")) {
            // Keys pressed where the focus is (DOWN+ENTER in the articles), once no feed is refreshing.
            showRss();
            rssPane.pressForCapture(java.util.Arrays.stream(
                            action.substring("rss-keys:".length()).split("\\+"))
                    .map(key -> KeyCode.valueOf(key.trim().toUpperCase(java.util.Locale.ROOT)))
                    .toList());
        } else if (action.startsWith("settings-rss-rule-add")) {
            // settings-rss-rule-add, settings-rss-rule-add:<must contain>: the Add RSS Rule dialog from Settings → RSS.
            settingsWindow().show(stage);
            int colon = action.indexOf(':');
            settingsWindow().openRuleDialogForCapture(colon < 0 ? "" : action.substring(colon + 1));
        } else if (action.equals("rss-rule-from-title")) {
            // The context menu's Create rule from title on the first article, once the feeds are fetched.
            showRss();
            rssPane.actOnArticleForCapture(false);
        } else if (action.equals("rss-download")) {
            showRss();
            rssPane.actOnArticleForCapture(true);
        } else if (action.startsWith("settings-rss-add")) {
            settingsWindow().show(stage);
            int colon = action.indexOf(':');
            settingsWindow().openRssDialogForCapture(colon < 0 ? "" : action.substring(colon + 1));
        } else if (action.equals("search")) {
            showSearch();
        } else if (action.startsWith("search:")) {
            showSearch();
            searchPane.setQuery(action.substring("search:".length()));
            searchPane.runSearch();
        } else if (action.equals("search-clear")) {
            // After the running search, if any, so the shot is of a tab that had rows.
            searchPane.afterSearchForCapture(() -> command("search.clear").run().run());
        } else if (action.startsWith("search-filter:")) {
            // The results filter typed once the search has ended, '~' for a space.
            showSearch();
            searchPane.setFilterForCapture(
                    action.substring("search-filter:".length()).replace('~', ' '), this::printSearchForCapture);
        } else if (action.startsWith("search-keys:")) {
            // Keys pressed in the results table (DOWN+ENTER): the keyboard path to the Add dialog.
            showSearch();
            searchPane.pressForCapture(java.util.Arrays.stream(
                            action.substring("search-keys:".length()).split("\\+"))
                    .map(key -> KeyCode.valueOf(key.trim().toUpperCase(java.util.Locale.ROOT)))
                    .toList());
        } else if (action.startsWith("create-publish:")) {
            // Publish as updatable ticked and the key's name typed, in the dialog create opened.
            createTorrent();
            if (createDialog != null) createDialog.publishForCapture(action.substring("create-publish:".length()));
        } else if (action.startsWith("create")) {
            // create, create:<path> (the dialog with the source filled in), create-run:<path> (and
            // created into a temporary file with seeding on, the Save As chooser skipped).
            int colon = action.indexOf(':');
            createTorrent();
            if (createDialog != null && colon > 0) {
                Path path = Path.of(action.substring(colon + 1));
                createDialog.setSource(path);
                if (action.startsWith("create-run:")) {
                    try {
                        Path target =
                                Files.createTempDirectory("torrenta-create").resolve(CreateText.fileName(path));
                        createDialog.createForCapture(target);
                    } catch (IOException e) {
                        System.err.println("capture: no temporary folder: " + e.getMessage());
                    }
                }
            }
        } else if (action.equals("dialog-add")) {
            if (currentDialog != null && currentDialog.isShowing()) currentDialog.confirm();
        } else if (action.equals("content-skip")) {
            if (currentDialog != null && currentDialog.isShowing()) currentDialog.skipFlaggedForCapture();
        } else if (action.startsWith("dialog-press:")) {
            if (currentDialog != null && currentDialog.isShowing())
                currentDialog.pressForCapture(action.substring("dialog-press:".length()));
        } else if (action.startsWith("dialog-key:")) {
            if (currentDialog != null && currentDialog.isShowing())
                currentDialog.keyForCapture(KeyCode.valueOf(action.substring("dialog-key:".length())));
        } else if (action.startsWith("add-tags:")) {
            // The Add dialog's tags, typed into the focused field; `~` for a space, `;` for a comma.
            if (currentDialog != null && currentDialog.isShowing())
                currentDialog.typeTagsForCapture(
                        action.substring("add-tags:".length()).replace('~', ' ').replace(';', ','));
        } else if (action.startsWith("link-name:")) {
            // The Add Link dialog's name, typed in; `~` for a space, the action list being trimmed.
            String typed = action.substring("link-name:".length()).replace('~', ' ');
            if (linkDialog != null && linkDialog.isShowing()) linkDialog.setNameForCapture(typed);
            else linkNameForCapture = typed;
        } else if (action.equals("link-download")) {
            if (linkDialog != null && linkDialog.isShowing()) linkDialog.confirm();
        } else if (action.startsWith("import-from:")) {
            // The Import dialog on this folder, not the ones found on this machine; `~` for a space.
            importFolderForCapture =
                    Path.of(action.substring("import-from:".length()).replace('~', ' '));
            Platform.runLater(this::importFromClient);
        } else if (action.equals("import-confirm")) {
            if (importDialog != null && importDialog.isShowing()) importDialog.confirmWhenLoaded();
            else importConfirmForCapture = true;
        } else if (action.startsWith("set-location:")) {
            // The Set Location dialog with this folder typed in, so its free-space line can be read;
            // the dialog opens on a later pulse, so the folder waits for it.
            locationForCapture = action.substring("set-location:".length());
            setLocation();
        } else if (action.equals("choose-files")) {
            selectedTorrents().stream().findFirst().ifPresent(t -> chooseFiles(t.id()));
        } else if (action.startsWith("dialog-category:")) {
            if (currentDialog != null && currentDialog.isShowing())
                currentDialog.selectCategoryForCapture(action.substring("dialog-category:".length()));
        } else if (action.startsWith("sidebar:")) {
            chooseFilter(SidebarFilter.parse(action.substring("sidebar:".length())));
        } else if (action.startsWith("sidebar-click:")) {
            // A click on a section's heading (status, category, tag, tracker): the mouse's fold.
            sidebar.clickHeadingForCapture(action.substring("sidebar-click:".length()));
        } else if (action.startsWith("sidebar-drag:")) {
            // A drag of the edge that faces the list by this many px (negative is leftwards).
            sidebar.dragForCapture(Double.parseDouble(action.substring("sidebar-drag:".length())));
        } else if (action.startsWith("divider-drag:")) {
            if (!split.getDividers().isEmpty()) {
                double from = split.getDividerPositions()[0];
                double to = Double.parseDouble(action.substring("divider-drag:".length()));
                int steps = 40;
                for (int i = 1; i <= steps; i++) split.setDividerPosition(0, from + (to - from) * i / steps);
            }
        } else if (action.startsWith("sidebar-keys:")) {
            // Focus the sidebar and press these keys in turn (DOWN+DOWN+SPACE; the comma is the hook's own separator):
            // the keyboard path.
            focusSidebar();
            for (String key : action.substring("sidebar-keys:".length()).split("\\+"))
                sidebar.pressForCapture(
                        javafx.scene.input.KeyCode.valueOf(key.trim().toUpperCase(java.util.Locale.ROOT)));
        } else if (action.startsWith("omnibox:")) {
            // The action list is split on commas and trimmed, so a trailing space (what commits
            // a chip) could not be passed; a tilde stands for one.
            filter.requestFocus();
            filter.setText(action.substring("omnibox:".length()).replace('~', ' '));
        } else if (action.startsWith("omnibox-key:")) {
            filter.requestFocus();
            KeyCode code = KeyCode.valueOf(action.substring("omnibox-key:".length()));
            filter.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
        } else if (action.startsWith("table-key:")) {
            table.requestFocus();
            KeyCode code = KeyCode.valueOf(action.substring("table-key:".length()));
            table.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
        } else if (action.startsWith("focus-key:")) {
            // focus-key:CTRL+SHIFT+TAB: a key pressed where the focus is, through the scene's
            // filters, which is where Ctrl+Tab is caught.
            List<String> parts = List.of(action.substring("focus-key:".length()).split("\\+"));
            KeyCode code = KeyCode.valueOf(parts.getLast());
            javafx.scene.Node owner = stage.getScene().getFocusOwner();
            javafx.event.Event.fireEvent(
                    owner == null ? stage.getScene().getRoot() : owner,
                    new KeyEvent(
                            KeyEvent.KEY_PRESSED,
                            "",
                            "",
                            code,
                            parts.contains("SHIFT"),
                            parts.contains("CTRL"),
                            parts.contains("ALT"),
                            parts.contains("META")));
        } else if (action.startsWith("rename:")) {
            // rename:<name>: the selection's Rename dialog, filled and confirmed ("~" is a space).
            renameForCapture = action.substring("rename:".length()).replace('~', ' ');
            renameTorrent();
        } else if (action.startsWith("save-view:")) {
            // save-view:<name>: Save Filter as View on the omnibox's query, named ("~" is a space).
            saveViewForCapture = action.substring("save-view:".length()).replace('~', ' ');
            saveView();
        } else if (action.startsWith("pick-view:")) {
            // pick-view:<n>: the n-th saved view chosen, as Shortcut+Alt+n does from the list.
            chooseSavedView(
                    Integer.parseInt(action.substring("pick-view:".length()).trim()));
        } else if (action.equals("quit")) {
            // File → Quit as the tray's and the system's Quit reach it: whatever dialog is open.
            System.out.println("capture: quit-nested=" + Platform.isNestedLoopRunning());
            quit();
        } else if (action.equals("remove-confirmed")) {
            // Remove (the files kept) on the selection, its question answered yes.
            RemoveConfirm.answerForCapture = true;
            remove(false);
            // An undoable removal asks nothing (CONF-07): the answer must not wait for the next question.
            RemoveConfirm.answerForCapture = null;
        } else if (action.equals("remove-data-confirmed")) {
            // Remove with files on the selection, its question answered yes: to the trash by default.
            RemoveConfirm.answerForCapture = true;
            remove(true);
            RemoveConfirm.answerForCapture = null;
        } else if (action.startsWith("undo-after:")) {
            // Shortcut+Z, that many milliseconds later: after the worker an undoable action ran on.
            javafx.animation.PauseTransition later = new javafx.animation.PauseTransition(javafx.util.Duration.millis(
                    Long.parseLong(action.substring("undo-after:".length()).trim())));
            later.setOnFinished(e -> {
                System.out.println("capture: undo=offered " + undoOffer.isVisible() + ", kept " + undoStack.size());
                undoNewest();
            });
            later.play();
        } else if (action.startsWith("config-export:")) {
            exportConfigurationTo(Path.of(action.substring("config-export:".length())));
        } else if (action.startsWith("config-import:")) {
            importConfigurationFrom(Path.of(action.substring("config-import:".length())));
        } else if (action.startsWith("export-to:")) {
            // The selection exported into a folder, as Export does past its (native) chooser.
            exportInto(selectedTorrents(), Path.of(action.substring("export-to:".length())));
        } else if (action.equals("select-first")) {
            table.getSelectionModel().clearAndSelect(0);
        } else if (action.startsWith("select-rows:")) {
            // select-rows:<i>+<j>…: those shown rows selected, the last one focused.
            table.getSelectionModel().clearSelection();
            for (String index : action.substring("select-rows:".length()).split("\\+"))
                table.getSelectionModel().select(Integer.parseInt(index));
        } else if (action.startsWith("sort:")) {
            // sort:<column id>[:desc]: the list sorted by that column, as a click on its header.
            String[] spec = action.substring("sort:".length()).split(":");
            table.getColumns().stream()
                    .filter(c -> spec[0].equals(c.getId()))
                    .findFirst()
                    .ifPresentOrElse(
                            c -> {
                                c.setSortType(
                                        spec.length > 1 && spec[1].equals("desc")
                                                ? TableColumn.SortType.DESCENDING
                                                : TableColumn.SortType.ASCENDING);
                                table.getSortOrder().setAll(List.of(c));
                            },
                            () -> System.err.println("capture: no column " + spec[0]));
        } else if (action.startsWith("detail:")) {
            showDetail();
            detail.selectTab(action.substring("detail:".length()));
        } else if (action.equals("remedy") || action.startsWith("remedy:")) {
            // remedy or remedy:<NAME> (SKIP_FILE, REANNOUNCE …): pressed once a card offers it.
            showDetail();
            detail.pressRemedyForCapture(
                    action.equals("remedy") ? null : Diagnosis.Remedy.valueOf(action.substring("remedy:".length())));
        } else if (action.startsWith("web-seeds-add:")) {
            // web-seeds-add:<urls>: the Trackers tab's Add Web Seeds dialog, filled and confirmed
            // ("~" is a space, between URLs).
            showDetail();
            detail.addWebSeedsForCapture(
                    action.substring("web-seeds-add:".length()).replace('~', ' '));
        } else if (action.startsWith("web-seed-remove:")) {
            showDetail();
            detail.removeWebSeedForCapture(Integer.parseInt(action.substring("web-seed-remove:".length())));
        } else if (action.startsWith("files-rename:")) {
            // files-rename:<row>:<name>: that visible row of the Files tab renamed ("~" is a space).
            String[] parts = action.substring("files-rename:".length()).split(":", 2);
            showDetail();
            detail.renameFileForCapture(Integer.parseInt(parts[0]), parts[1].replace('~', ' '));
        } else if (action.startsWith("files-priority:")) {
            // files-priority:<row>:<IGNORE|LOW|NORMAL|HIGH>: that visible row's priority, as its cell sets it.
            String[] parts = action.substring("files-priority:".length()).split(":", 2);
            showDetail();
            detail.setFilePriorityForCapture(
                    Integer.parseInt(parts[0]), com.torrenta.engine.Priority.valueOf(parts[1]));
        } else if (action.startsWith("files-stream:")) {
            // files-stream:<row>: Stream in Player on that visible row of the Files tab.
            showDetail();
            detail.streamFileForCapture(Integer.parseInt(action.substring("files-stream:".length())));
        } else if (action.startsWith("files-menu")) {
            // files-menu or files-menu:<row>: the Files tab's context menu on that visible row.
            int colon = action.indexOf(':');
            showDetail();
            detail.showFilesMenuForCapture(colon < 0 ? 0 : Integer.parseInt(action.substring(colon + 1)));
        } else if (action.startsWith("menu:")) {
            // Open a menu of the bar by its title (menu:File); the PNG is then of the popup.
            // menu:Torrent>Queue opens that submenu too; the PNG is then of the submenu.
            String[] titles = action.substring("menu:".length()).split(">");
            Menu menu = menuBar.getMenus().stream()
                    .filter(m -> m.getText().equalsIgnoreCase(titles[0]))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("no menu " + titles[0]));
            menu.show();
            for (int i = 1; i < titles.length; i++) {
                // A submenu opens from the keyboard, as a hand would: Down to its row, then Right.
                // Menu.show() on a submenu sets a property its skin does not watch.
                String title = titles[i];
                int row = 0;
                for (MenuItem item : menu.getItems()) {
                    if (item instanceof SeparatorMenuItem || !item.isVisible()) continue;
                    row++;
                    if (item instanceof Menu && item.getText().equalsIgnoreCase(title)) break;
                }
                javafx.stage.PopupWindow popup = shownPopup();
                if (popup == null) throw new IllegalArgumentException("no popup under " + title);
                javafx.scene.Node target = popup.getScene().getFocusOwner() != null
                        ? popup.getScene().getFocusOwner()
                        : popup.getScene().getRoot();
                for (int k = 0; k < row; k++) {
                    target.fireEvent(
                            new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DOWN, false, false, false, false));
                }
                target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT, false, false, false, false));
                menu = menu.getItems().stream()
                        .filter(item -> item instanceof Menu && item.getText().equalsIgnoreCase(title))
                        .map(Menu.class::cast)
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("no submenu " + title));
            }
        } else if (action.equals("peer-menu") || action.equals("peer-ban")) {
            // The Peers tab's context menu about the first peer, its lines printed; peer-ban then
            // presses Ban Peer. Two seconds on, so the detail poll has filled the tab after a
            // select-first in the same batch (allow for it in captureAfterMs).
            showDetail();
            detail.selectTab("peers");
            javafx.animation.PauseTransition later =
                    new javafx.animation.PauseTransition(javafx.util.Duration.seconds(2));
            later.setOnFinished(e -> {
                if (action.equals("peer-menu")) {
                    detail.showPeerMenuForCapture();
                    System.out.println("capture: peer-menu=" + detail.peerMenuLines());
                } else {
                    System.out.println("capture: peer-ban=" + detail.banFirstPeerForCapture() + " bans="
                            + settings.ipFilterBans());
                }
            });
            later.play();
        } else if (action.equals("context-menu")) {
            // The list's context menu, as a right-click on it would open it.
            table.getContextMenu().show(table, javafx.geometry.Side.BOTTOM, 0, 0);
        } else if (action.equals("palette")) {
            palette.show(offeredCommands());
        } else if (action.startsWith("palette:")) {
            // A palette already open keeps showing, its query replaced.
            if (!palette.isShowing()) palette.show(offeredCommands());
            palette.setQueryForCapture(action.substring("palette:".length()));
        } else if (List.of("torrent.remove", "torrent.removeWithData").contains(CommandRenames.current(action))) {
            // Its question is a modal showAndWait, which a capture's timeline may not open.
            Platform.runLater(command(CommandRenames.current(action)).run());
        } else {
            // A command by its id, or by the id it had before the ids were dotted.
            String id = CommandRenames.current(action);
            commands.stream()
                    .filter(c -> c.id().equals(id))
                    .findFirst()
                    .ifPresentOrElse(c -> c.run().run(), () -> System.err.println("capture: no command " + action));
        }
        System.out.println("capture: selected="
                + table.getSelectionModel().getSelectedItems().size());
        if (palette.isShowing()) System.out.println("capture: palette=" + palette.visibleCommands());
        if (logShowing())
            System.out.println("capture: log-window=showing shown="
                    + logWindow().shown() + " filter=\"" + logWindow().filter().getText() + "\"");
        if (!detail.logFilter().getText().isEmpty())
            System.out.println(
                    "capture: detail-log=filter=\"" + detail.logFilter().getText() + "\" lines=" + detail.logLines());
        if (messagePopup.isShowing()) System.out.println("capture: message-log=" + messagePopup.visibleLines());
        DebugLogWindow debugShown = debugLogWindow;
        if (debugShown != null && debugShown.isShowing()) {
            FindBar bar = debugShown.findBar();
            System.out.println("capture: debug-log=showing"
                    + (bar.isOpen()
                            ? " find=\"" + bar.field().getText() + "\" count=\"" + bar.countText() + "\" selected=\""
                                    + debugShown.selectedText() + "\""
                            : ""));
        }
        if (reportWindow != null && reportWindow.isShowing()) System.out.println("capture: report=showing");
        if (currentDialog != null && currentDialog.isShowing()) {
            System.out.println("capture: dialog=" + currentDialog.title());
            System.out.println("capture: add-dialog=" + currentDialog.summaryForCapture());
            System.out.println("capture: content-check=" + currentDialog.contentForCapture());
            System.out.println("capture: dialog-hint=" + currentDialog.hint());
            System.out.println("capture: add-tags=" + currentDialog.tagsForCapture());
        }
        if (limitsDialog != null && limitsDialog.isShowing())
            System.out.println("capture: dialog=" + limitsDialog.title());
        if (tagsDialog != null && tagsDialog.isShowing()) System.out.println("capture: dialog=" + tagsDialog.title());
        if (promptDialog != null && promptDialog.isShowing())
            System.out.println("capture: dialog=" + promptDialog.getTitle());
        if (sidebar.isVisible()) {
            System.out.println("capture: sidebar=" + sidebar.summary());
            System.out.println("capture: sidebar-width=" + Math.round(sidebar.getPrefWidth()) + " saved="
                    + settings.get(Settings.UI_SIDEBAR_WIDTH, ""));
        }
        System.out.println("capture: filter=" + sidebarSelection.describe() + " shown=" + filtered.size());
        System.out.println("capture: omnibox=" + omnibox.chips() + " text=\"" + filter.getText() + "\" mode="
                + omnibox.mode() + " query=\"" + omnibox.query() + "\"");
        System.out.println("capture: welcome=" + welcome.describeForCapture());
        System.out.println("capture: focus-sidebar=" + sidebar.hasFocus() + " cursor=" + sidebar.cursorForCapture());
        for (TorrentRow row : table.getItems()) {
            Torrent t = row.torrent();
            StatusLine line = StatusLine.of(t, row.quietSeconds(), shareLimitFor(t), settings.filesToPick(t.id()));
            System.out.println("capture: row=" + line.state().glyph() + " " + t.name() + " | " + line.text());
        }
        System.out.println("capture: layout=sidebar:"
                + SidebarPlace.of(sidebar.isVisible(), settings.sidebarSide()).id() + " detail:" + detailPlace.id());
        if (detailWanted) System.out.println("capture: detail=" + detail.summary());
        if (settingsShowing())
            System.out.println("capture: settings=" + settingsWindow().visibleRowsForCapture());
        if (settingsShowing())
            System.out.println("capture: settings-search=" + settingsWindow().searchStateForCapture());
        SettingsWindow opened = settingsWindowBuilt;
        if (opened != null && !opened.dialogTitle().isEmpty())
            System.out.println("capture: dialog=" + opened.dialogTitle());
        if (opened != null && !opened.searchStatus().isEmpty())
            System.out.println("capture: search=" + opened.searchStatus());
        if (settingsShowing())
            for (String row : settingsWindow().definitionsForCapture())
                System.out.println("capture: definition=" + row);
        if (settingsShowing() && !settingsWindow().definitionStatusForCapture().isEmpty())
            System.out.println("capture: definitions-status=" + settingsWindow().definitionStatusForCapture());
        if (session.watcher() != null) System.out.println("capture: watch=" + watchStatusText());
        System.out.println("capture: view=" + view.id() + " focus=" + focusForCapture());
        System.out.println("capture: view-strip=" + viewStrip.describe());
        System.out.println("capture: search-tab=" + (searchShowing() ? "showing" : "hidden"));
        if (searchShowing()) printSearchForCapture();
        System.out.println("capture: rss-tab=" + (rssShowing() ? "showing" : "hidden"));
        if (rssShowing()) {
            System.out.println("capture: rss-status=" + rssPane.statusText());
            for (String f : rssPane.feedsForCapture()) System.out.println("capture: rss-feed=" + f);
            for (String row : rssPane.rowsForCapture()) System.out.println("capture: rss-row=" + row);
            System.out.println("capture: rss-detail=" + rssPane.detailForCapture());
            if (!rssPane.dialogTitle().isEmpty())
                System.out.println("capture: dialog=" + rssPane.dialogTitle() + " | " + rssPane.dialogStatus());
        }
        if (opened != null && !opened.rssStatus().isEmpty())
            System.out.println("capture: rss-settings=" + opened.rssStatus());
        if (settingsShowing())
            for (String row : settingsWindow().rulesForCapture()) System.out.println("capture: rss-rule=" + row);
    }

    /** The Search tab's lines: after every action, and again once a filter typed by one applies. */
    private void printSearchForCapture() {
        System.out.println("capture: search-query=" + searchPane.queryText());
        System.out.println("capture: search-chips=" + searchPane.chipsForCapture());
        System.out.println(
                "capture: search-status=" + searchPane.statusText() + (searchPane.searching() ? " (searching)" : ""));
        System.out.println("capture: search-filter=" + searchPane.filterForCapture());
        for (String row : searchPane.rowsForCapture()) System.out.println("capture: search-row=" + row);
    }

    /**
     * Any thread: an event from a worker of the window's own (the automation) into the log. A
     * command's output lines go to the log only; the status bar keeps the line that says it ran.
     */
    private void reportFromWorker(EngineEvent event) {
        streamed.add(() -> {
            log.add(event);
            if (!event.message().startsWith(Automation.OUTPUT_PREFIX)) setStatus(event.message(), event.level());
        });
    }

    /**
     * FX thread. The engine has started and the session polls it; the window takes it from here,
     * and draws its polls from now ({@link #polled} ignores any before).
     */
    public void engineReady(Engine engine) {
        this.engine = engine;
        this.engineDescription = engine.description();
        applyCapabilities(engine.capabilities());
        refreshPublications();
        showEngineProblem(null);
        applyTitle();
        engineUp.countDown();
        setStatus(engineDescription);
    }

    // ---- watch folders --------------------------------------------------------------------------

    /** What the Settings page needs. */
    private final class WatchHost implements SettingsWindow.WatchHost {
        @Override
        public void watchFoldersChanged() {
            session.restartWatching();
        }

        @Override
        public String watchStatus() {
            return watchStatusText();
        }
    }

    private String watchStatusText() {
        WatchFolders w = session.watcher();
        return WatchFolders.statusText(
                watchStore.entries().size(), w == null ? List.of() : w.missing(), w != null && w.isRunning());
    }

    // ---- speed ----------------------------------------------------------------------------------

    /** What the session tells the window; any thread, so everything hops to the FX thread. */
    private final class SessionHost implements Session.Host {
        @Override
        public void seedingDone(EngineEvent event, Torrent torrent, boolean removed) {
            Platform.runLater(() -> {
                log.add(event);
                setStatus(event.message());
                if (removed) forgetOverride(torrent.id());
            });
        }

        @Override
        public void limitsRefreshed(
                boolean alternative,
                com.torrenta.session.SpeedMode.Reason reason,
                com.torrenta.session.SpeedMode.Reason paused) {
            Platform.runLater(() -> {
                // Why, in the pill: "Alt speed: on battery"; a condition's pause says so first.
                altSpeedToggle.setText(
                        paused != com.torrenta.session.SpeedMode.Reason.NONE
                                ? tr("status.heldPaused", paused.pill())
                                : tr("status.altSpeed", reason.pill()));
                altSpeedToggle.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("active"), alternative);
                altSpeedToggle.stateChanged();
                altSpeedOn = alternative;
                if (altSpeedItem != null) altSpeedItem.setSelected(alternative);
            });
        }

        @Override
        public void problem(EngineEvent event) {
            Platform.runLater(() -> setStatus(event.message(), event.level()));
        }

        @Override
        public void event(EngineEvent event) {
            streamed.add(() -> {
                log.add(event);
                setStatus(event.message(), event.level());
            });
        }

        @Override
        public void engineReady(Engine engine) {
            Platform.runLater(() -> MainWindow.this.engineReady(engine));
        }

        @Override
        public void engineFailed(EngineException failure) {
            Platform.runLater(() -> MainWindow.this.engineFailed(failure));
        }

        @Override
        public void report(EngineEvent event) {
            reportFromWorker(event);
        }

        @Override
        public void watchStatusChanged() {
            // On the FX thread, and only once the window exists: a status nobody can see is no work.
            Platform.runLater(() -> ifSettingsBuilt(SettingsWindow::refreshWatchStatus));
        }

        @Override
        public void ipFilterReport(String text) {
            reportIpFilter(text);
        }
    }

    private void toggleAlternativeSpeed() {
        boolean on = !settings.engineSettings().speed().alternativeOn();
        settings.set(Settings.SPEED_ALT_ON, String.valueOf(on));
        settings.saveLater();
        setStatus(on ? tr("status.altSpeedLimitsOn") : tr("status.altSpeedLimitsOff"));
        applyEngineSettings();
    }

    // ---- settings sync --------------------------------------------------------------------------

    /** What a sync round needs from the window. */
    private final class SyncHost implements SettingsSync.Host {
        @Override
        public void reportStatus(String text) {
            setStatus(text);
        }

        @Override
        public void settingsApplied() {
            // The file changed under every reader: re-apply what the settings drive.
            Theme.forSetting(settings.theme()).apply();
            applyEngineSettings();
            applyAppearance();
            applyKeybindings();
            refreshIpFilter(false);
            if (settingsShowing()) settingsWindow().reloadFromSettings();
        }

        @Override
        public void labelsApplied(SyncLabels.Change change) {
            LabelsHost labelsHost = new LabelsHost();
            for (String name : change.removedCategories()) labelsHost.categoryDeleted(name);
            for (String name : change.removedTags()) labelsHost.tagDeleted(name);
            labelsHost.labelsChanged();
            ifSettingsBuilt(sw -> sw.reloadLabels());
        }

        @Override
        public void searchApplied() {
            reportDefinitionProblems();
            searchPane.reloadProviders();
            ifSettingsBuilt(sw -> sw.reloadSearchPage());
        }

        @Override
        public boolean windowFocused() {
            return stage.isFocused();
        }
    }

    // ---- IP filter ------------------------------------------------------------------------------

    private void refreshIpFilter(boolean force) {
        session.refreshIpFilter(force);
    }

    private void reportIpFilter(String text) {
        Platform.runLater(() -> {
            setStatus(text);
            ifSettingsBuilt(sw -> sw.refreshIpFilterStatus());
        });
    }

    private String ipFilterStatusText() {
        if (capabilities.lacks(Engine.Capability.IP_FILTER)) return session.blocklistStatus();
        IpFilterController.Status s = session.ipFilter().status();
        long blocked = engine == null ? 0 : engine.blockedPeers();
        if (s.loadedAt() == 0) return s.note().isEmpty() ? tr("status.ipFilter.nothingLoaded") : s.note();
        return tr(
                "status.ipFilter.loaded",
                s.ranges(),
                Format.dateTime(s.loadedAt() / 1000),
                s.skipped(),
                s.note().isEmpty() ? 0 : 1,
                s.note(),
                blocked);
    }

    /** From the Peers tab: the address (without its port) joins the manual bans, and the filter is on. */
    private void banPeer(String address) {
        String ip = Actions.peerHost(address);
        List<String> bans = new ArrayList<>(settings.ipFilterBans());
        if (!bans.contains(ip)) bans.add(ip);
        settings.setIpFilterBans(bans);
        settings.set(Settings.IPFILTER_ENABLED, "true");
        settings.saveLater();
        say("status.banned", ip);
        refreshIpFilter(false);
    }

    /** A connection setting changed: the engine takes it live, on a worker. */
    private void applyEngineSettings() {
        if (engine == null) return;
        Engine e = engine;
        var current = settings.engineSettings();
        session.settingsChanged(current);
        Thread.ofVirtual().name("engine-settings").start(() -> {
            try {
                e.applySettings(current);
                session.refreshLimits();
            } catch (EngineException ex) {
                Platform.runLater(() -> setStatus(ex.getMessage(), EngineEvent.Level.ERROR));
            }
        });
    }

    // ---- updates --------------------------------------------------------------------------------

    /**
     * The automatic check: {@link UpdateStart#AFTER_FIRST_FRAME} after the first frame (DIAG-05),
     * then once a process, at most once a day, and only if the setting allows; says nothing on
     * failure. FX thread.
     */
    private void checkForUpdatesAfterFirstFrame() {
        afterFirstFrame(() -> {
            javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(
                    javafx.util.Duration.millis(UpdateStart.AFTER_FIRST_FRAME.toMillis()));
            wait.setOnFinished(e -> maybeCheckForUpdates());
            wait.play();
        });
    }

    /**
     * FX thread: runs {@code task} once the window's first frame is laid out (PERF-15), so what
     * nobody waits for starts after it. A window that starts hidden behind the tray paints no
     * frame: the task then runs on the next turn of the FX thread.
     */
    public void afterFirstFrame(Runnable task) {
        if (!stage.isShowing()) {
            Platform.runLater(task);
            return;
        }
        Scene scene = stage.getScene();
        Runnable[] firstFrame = new Runnable[1];
        firstFrame[0] = () -> {
            scene.removePostLayoutPulseListener(firstFrame[0]);
            task.run();
        };
        scene.addPostLayoutPulseListener(firstFrame[0]);
    }

    private void maybeCheckForUpdates() {
        long now = System.currentTimeMillis();
        if (!UpdateStart.due(settings.updateCheck(), settings.lastUpdateCheck(), now)) return;
        settings.setLastUpdateCheck(now);
        settings.saveLater();
        startUpdateCheck(outcome -> onUpdateOutcome(outcome, false));
    }

    /** Runs a check, keeping what the About panel shows in step with it. */
    private void startUpdateCheck(java.util.function.Consumer<UpdateService.Outcome> then) {
        updateChecking = true;
        refreshAboutUpdate();
        updates.check(AppInfo.VERSION, outcome -> {
            updateChecking = false;
            updateError = outcome.error();
            updateAnswered = outcome.error() == null;
            then.accept(outcome);
            refreshAboutUpdate();
        });
    }

    private AboutDialog.UpdateStatus updateStatus() {
        return new AboutDialog.UpdateStatus(
                updateChecking, availableUpdate, updateError, settings.lastUpdateCheck(), updateAnswered);
    }

    private void refreshAboutUpdate() {
        if (aboutDialog != null && aboutDialog.isShowing()) AboutDialog.showUpdate(aboutDialog, updateStatus());
    }

    /** The user asked: ignores the interval, the setting and the skipped version, and always reports. */
    private void checkForUpdatesNow() {
        say("status.checkingUpdates");
        settings.setLastUpdateCheck(System.currentTimeMillis());
        settings.saveLater();
        startUpdateCheck(outcome -> {
            onUpdateOutcome(outcome, true);
            if (outcome.error() != null) say("status.updateFailed", outcome.error());
            else if (outcome.latest() != null)
                setStatus(tr(
                        "status.updateAvailable", AppInfo.NAME, outcome.latest().version()));
            else say("status.upToDate", AppInfo.NAME, AppInfo.VERSION);
        });
    }

    /** FX thread. */
    private void onUpdateOutcome(UpdateService.Outcome outcome, boolean manual) {
        ReleaseInfo latest = outcome.latest();
        if (!outcome.available() || latest == null) return;
        if (!manual && latest.version().equals(settings.dismissedUpdate())) return;
        availableUpdate = latest;
        downloadUpdateItem.setVisible(true);
        skipUpdateItem.setVisible(true);
        updateOffered.set(true);
        updateBadge.setText(tr("status.updateBadge", availableUpdate.version()));
        updateBadge.setVisible(true);
        updateBadge.setManaged(true);
        if (!manual) say("status.updateAvailable", AppInfo.NAME, availableUpdate.version());
    }

    /** Help → About: one panel at a time, brought back if it is already open. */
    private void showAbout() {
        if (aboutDialog != null && aboutDialog.isShowing()) {
            aboutDialog.getDialogPane().getScene().getWindow().requestFocus();
            return;
        }
        aboutDialog = AboutDialog.create(
                stage, settings.file(), opener, updateStatus(), this::checkForUpdatesNow, this::showPauta);
        aboutDialog.show();
    }

    /** Help → Pauta Conformance (PWIN-01): one window at a time, brought back if it is already open. */
    private void showPauta() {
        if (pautaWindow != null && pautaWindow.dialog().isShowing()) {
            pautaWindow.dialog().getDialogPane().getScene().getWindow().requestFocus();
            return;
        }
        PautaWindow window = new PautaWindow(stage, opener);
        pautaWindow = window;
        window.show();
    }

    private void downloadUpdate() {
        if (availableUpdate == null) return;
        String url = availableUpdate.url().isEmpty() ? AppInfo.RELEASES_PAGE : availableUpdate.url();
        opener.accept(url);
    }

    private void skipUpdate() {
        if (availableUpdate == null) return;
        settings.setDismissedUpdate(availableUpdate.version());
        settings.saveLater();
        say("status.updateSkipped", AppInfo.NAME, availableUpdate.version());
        availableUpdate = null;
        downloadUpdateItem.setVisible(false);
        skipUpdateItem.setVisible(false);
        updateOffered.set(false);
        updateBadge.setVisible(false);
        updateBadge.setManaged(false);
        refreshAboutUpdate();
    }

    /** The About panel's bounds and the window's, or empty when it is closed; read by the capture hook. */
    public String aboutBoundsForCapture() {
        if (aboutDialog == null || !aboutDialog.isShowing()) return "";
        javafx.stage.Window panel = aboutDialog.getDialogPane().getScene().getWindow();
        return String.format(
                "panel=%.0f,%.0f %.0fx%.0f window=%.0f,%.0f %.0fx%.0f",
                panel.getX(),
                panel.getY(),
                panel.getWidth(),
                panel.getHeight(),
                stage.getX(),
                stage.getY(),
                stage.getWidth(),
                stage.getHeight());
    }

    /** The newer version found, or empty; read by the capture hook. */
    public String availableUpdateVersion() {
        return availableUpdate == null ? "" : availableUpdate.version();
    }

    /** FX thread. The engine could not start; the window stays up so the message can be read. */
    public void engineFailed(EngineException failure) {
        String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
        setStatus(message, EngineEvent.Level.ERROR);
        showEngineProblem(message);
    }

    /** FX thread. The empty state says why the engine is not there, or nothing when it is. */
    private void showEngineProblem(@Nullable String message) {
        boolean down = message != null;
        engineDown.set(down);
        if (engineProblem == null) return;
        engineProblemText.setText(down ? message : "");
        engineProblem.setVisible(down);
        engineProblem.setManaged(down);
    }

    // ---- the engine's life ----------------------------------------------------------------------

    /** How the session builds an engine for a profile; App's, since the stores and the settings are its. */
    public void setEngineFactory(Session.EngineFactory factory) {
        session.setEngineFactory(factory);
    }

    /** The profile in use; the local engine's until {@link #startEngine} says otherwise. */
    public EngineProfile profile() {
        return profile;
    }

    /**
     * FX thread. The session builds the engine for {@code next} and starts it on a thread of its
     * own (loading a native library or reaching a daemon takes longer than a frame should wait);
     * the status bar says so meanwhile and the title names a remote profile. {@link #engineReady}
     * or {@link #engineFailed} follows on the FX thread.
     */
    public void startEngine(EngineProfile next) {
        engineStarting(next);
        session.startEngine(next);
    }

    /** FX thread: what the window says while an engine for {@code next} comes up. */
    private void engineStarting(EngineProfile next) {
        profile = next;
        applyTitle();
        showEngineProblem(null);
        setStatus(
                next.isLocal() ? tr("status.starting") : tr("status.connecting", next.displayName(), next.hostLine()));
    }

    /** Any thread, from App.stop after the poll: stops the engine in use, if one came up. */
    public void stopEngine() {
        engine = null;
        session.stopEngine();
    }

    /**
     * FX thread. Another profile was chosen: remembered for the next start, and the engine is
     * replaced in place when it is not the one running. The list empties while the new one comes
     * up; the session stops the poll, the watcher and the old engine first, on their own threads.
     */
    private void switchProfile(EngineProfile next) {
        settings.setEngineProfile(next.id());
        settings.saveLater();
        ifSettingsBuilt(sw -> sw.refreshProfiles());
        if (next.id().equals(profile.id()) && engine != null) {
            say("status.profileInUse", next.displayName());
            return;
        }
        engine = null;
        engineDescription = "";
        fetchWatch = null;
        long now = System.currentTimeMillis() / 1000;
        rows.apply(List.of(), now);
        refreshSidebar(List.of());
        detail.clear();
        showRates(Engine.Rates.ZERO, 0);
        engineStarting(next);
        session.switchTo(next);
    }

    /** FX thread. A list of the profiles to pick from; the choice switches at once. */
    private void chooseProfile() {
        record Choice(EngineProfile profile) {
            @Override
            public String toString() {
                return profile.displayName();
            }
        }
        List<Choice> choices = profiles.all().stream().map(Choice::new).toList();
        Choice current = choices.stream()
                .filter(c -> c.profile().id().equals(profile.id()))
                .findFirst()
                .orElse(choices.get(0));
        pick(tr("dialog.switchProfile.header"), choices, Choice::toString, current, c -> switchProfile(c.profile()));
    }

    /**
     * The one picker (QOPEN-01): a card over the window to choose one of {@code items} by typing,
     * titled {@code what}; {@code chosen} runs once it has closed. The palette, if up, gives way.
     */
    private <T> void pick(
            String what, List<T> items, Function<T, String> label, @Nullable T current, Consumer<T> chosen) {
        if (palette.isShowing()) palette.hide();
        Picker<T> picker = new Picker<>(host, this::focusList);
        picker.setKeys(paletteKeys());
        openPicker = picker;
        picker.show(what, items, label, current, chosen);
    }

    /** The picker last opened: the test's. */
    private @Nullable Picker<?> openPicker;

    @Nullable
    Picker<?> pickerForTest() {
        Picker<?> p = openPicker;
        return p != null && p.isShowing() ? p : null;
    }

    /** The window title: the app's name, and the profile's when the engine is a remote daemon. */
    private void applyTitle() {
        stage.setTitle(
                profile.isLocal() ? AppInfo.NAME : tr("window.title.remote", AppInfo.NAME, profile.displayName()));
    }

    /** What the Settings → Engine page needs of the window; FX thread. */
    private final class ProfilesHost implements SettingsWindow.ProfilesHost {
        @Override
        public void switchTo(EngineProfile next) {
            switchProfile(next);
        }

        @Override
        public EngineProfile inUse() {
            return profile;
        }

        @Override
        public String engineLine() {
            return engineDescription;
        }
    }

    /**
     * A {@code .torrent} path, a URL to one, or a {@code magnet:} link — from the command line, a
     * drop, the clipboard or a dialog — opens the Add dialog for it. Reading, fetching and decoding
     * happen on a worker; the dialog opens on the FX thread when there is something to show.
     */
    public void addInput(String input) {
        addInput(input, null);
    }

    /**
     * The Add dialog's defaults: the settings', with the engine's own folder in place of this
     * machine's when the files are not here (a daemon's download folder is a path on its machine).
     * Any thread.
     */
    private AddDefaults addDefaults() {
        return session.addDefaults();
    }

    /** {@code via} is for the dialog's header; null reads it off the input itself. */
    private void addInput(String input, AddDialog.@Nullable Via via) {
        if (engine == null) {
            session.input(input);
            return;
        }
        String text = input.trim();
        Engine e = engine;
        boolean withoutAsking = settings.addWithoutAsking();
        AddDefaults defaults = addDefaults();
        Thread.ofVirtual().name("engine-inspect").start(() -> {
            try {
                if (Inputs.isDirectLink(text)) {
                    // Not a torrent: curl downloads it, on this machine. The dialog asks where and
                    // under what name, unless the setting says to add without asking.
                    if (withoutAsking) {
                        Torrent added = e.addLink(LinkRequest.of(text));
                        Platform.runLater(() -> say("status.directAdded", added.name()));
                    } else {
                        Platform.runLater(() -> openLinkDialog(text));
                    }
                    return;
                }
                Inputs.Kind kind = Inputs.classify(text);
                AddDialog.Via shownVia = via != null
                        ? via
                        : switch (kind) {
                            case MAGNET -> AddDialog.Via.MAGNET;
                            case FILE -> AddDialog.Via.FILE;
                            case URL -> AddDialog.Via.URL;
                        };
                AddRequest.Source source = session.resolve(text);
                addSource(e, source, shownVia, withoutAsking, defaults);
            } catch (EngineException | IOException | RuntimeException ex) {
                String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                Platform.runLater(() -> setStatus(message));
            }
        });
    }

    /**
     * FX thread. File → Import from another client…: the dialog on the qBittorrent folders found on
     * this machine (or the capture hook's), each read and planned on a worker, then the chosen
     * torrents brought over on another; the session logs the summary and each failure.
     */
    /** File → Export Configuration…: the config folder as a zip named for the time (SET-12). */
    private void exportConfiguration() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(tr("dialog.exportConfig.title"));
        chooser.setInitialFileName(com.torrenta.store.ConfigArchive.fileName(java.time.LocalDateTime.now()));
        chooser.getExtensionFilters()
                .add(new javafx.stage.FileChooser.ExtensionFilter(tr("settings.search.export.filter"), "*.zip"));
        java.io.File chosen = chooser.showSaveDialog(stage);
        if (chosen != null) exportConfigurationTo(chosen.toPath());
    }

    /** Writes the zip on a virtual thread, the settings saved first, and says how it went. */
    void exportConfigurationTo(Path zip) {
        Thread.ofVirtual().name("config-export").start(() -> {
            // What is still queued lands first, off the FX thread (PERF-01).
            settings.flush();
            com.torrenta.store.StoreWrites.flush();
            try {
                int files = com.torrenta.store.ConfigArchive.export(configDir, zip);
                Platform.runLater(() -> say("status.configExported", files, zip));
            } catch (IOException | RuntimeException e) {
                String why = String.valueOf(e.getMessage());
                Platform.runLater(() -> say("status.configExportFailed", zip, why));
            }
        });
    }

    /** File → Import Configuration…: a zip Export wrote, put in place at the next start (SET-12). */
    private void importConfiguration() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(tr("dialog.importConfig.title"));
        chooser.getExtensionFilters()
                .add(new javafx.stage.FileChooser.ExtensionFilter(tr("settings.search.export.filter"), "*.zip"));
        java.io.File chosen = chooser.showOpenDialog(stage);
        if (chosen != null) importConfigurationFrom(chosen.toPath());
    }

    /** Stages the zip's files on a virtual thread and says they take effect at the next start. */
    void importConfigurationFrom(Path zip) {
        Thread.ofVirtual().name("config-import").start(() -> {
            try {
                int files = com.torrenta.store.ConfigArchive.stage(zip, configDir);
                Platform.runLater(() -> say("status.configImported", files, zip, AppInfo.NAME));
            } catch (IOException | RuntimeException e) {
                String why = String.valueOf(e.getMessage());
                Platform.runLater(() -> say("status.configImportFailed", zip, why));
            }
        });
    }

    private void importFromClient() {
        if (engine == null || (importDialog != null && importDialog.isShowing())) return;
        Path home = Path.of(System.getProperty("user.home"));
        if (importFolderForCapture != null) {
            importFrom(home, List.of());
            return;
        }
        // The other clients' folders looked for on a virtual thread (PERF-01), the dialog opened after.
        OffFx.run("import-find", () -> {
            List<Path> found = ImportText.found(com.torrenta.Os.name(), home, System.getenv());
            OffFx.back(() -> importFrom(home, found));
        });
    }

    /** The Import dialog over the folders {@code found}, then the import of what was ticked. */
    private void importFrom(Path home, List<Path> found) {
        if (engine == null || (importDialog != null && importDialog.isShowing())) return;
        ImportDialog dialog = new ImportDialog(stage, found, folder -> loadImport(folder, home));
        if (importFolderForCapture != null) {
            dialog.showFolder(importFolderForCapture);
            importFolderForCapture = null;
        }
        if (importConfirmForCapture) {
            dialog.confirmWhenLoaded();
            importConfirmForCapture = false;
        }
        importDialog = dialog;
        Optional<List<com.torrenta.migrate.ImportPlan.Item>> chosen = dialog.showAndWait();
        importDialog = null;
        table.requestFocus();
        if (chosen.isEmpty()) return;
        say("status.importing", chosen.get().size());
        Thread.ofVirtual().name("engine-import").start(() -> {
            try {
                session.importTorrents(chosen.get());
            } catch (EngineException ex) {
                OffFx.back(() -> setStatus(ex.getMessage(), EngineEvent.Level.ERROR));
            }
        });
    }

    /** Worker. One folder read and planned against the torrents the engine has now: whichever client's it is. */
    private ImportText.Loaded loadImport(Path folder, Path home) {
        java.util.Map<String, String> env = System.getenv();
        Engine e = engine;
        java.util.Set<String> ids = new java.util.HashSet<>();
        if (e != null) for (Torrent t : e.torrents()) ids.add(t.id());
        if (com.torrenta.migrate.TransmissionReader.isConfigFolder(folder)) {
            com.torrenta.migrate.TransmissionReader.Found found = com.torrenta.migrate.TransmissionReader.read(folder);
            for (String line : found.unreadable()) LOG.warning("Import: not readable in " + folder + ": " + line);
            boolean running = com.torrenta.migrate.TransmissionReader.running(folder);
            return new ImportText.Loaded(
                    folder,
                    com.torrenta.migrate.ImportPlan.of(
                            found.candidates(), ids, com.torrenta.migrate.ImportPlan::sizeOnDisk, running),
                    false,
                    running,
                    found.unreadable(),
                    com.torrenta.migrate.TransmissionReader.CLIENT);
        }
        if (com.torrenta.migrate.DelugeReader.isConfigFolder(folder)) {
            com.torrenta.migrate.DelugeReader.Found found = com.torrenta.migrate.DelugeReader.read(folder);
            for (String line : found.unreadable()) LOG.warning("Import: not readable in " + folder + ": " + line);
            boolean running = com.torrenta.migrate.DelugeReader.running(folder);
            return new ImportText.Loaded(
                    folder,
                    com.torrenta.migrate.ImportPlan.of(
                            found.candidates(), ids, com.torrenta.migrate.ImportPlan::sizeOnDisk, running),
                    false,
                    running,
                    found.unreadable(),
                    com.torrenta.migrate.DelugeReader.CLIENT);
        }
        com.torrenta.migrate.QbittorrentReader.Found found =
                com.torrenta.migrate.QbittorrentReader.read(folder, home, env);
        // The dialog's note counts them; which ones is here, in the debug log.
        for (String line : found.unreadable()) LOG.warning("Import: not readable in " + found.backup() + ": " + line);
        boolean running = com.torrenta.migrate.QbittorrentReader.running(found.backup(), home, env);
        return new ImportText.Loaded(
                found.backup(),
                com.torrenta.migrate.ImportPlan.of(
                        found.candidates(), ids, com.torrenta.migrate.ImportPlan::sizeOnDisk, running),
                found.sqlite(),
                running,
                found.unreadable(),
                com.torrenta.migrate.QbittorrentReader.CLIENT);
    }

    /**
     * FX thread. The Add Link dialog for a link that is not a torrent: the folder (this machine's
     * download folder to start with, whatever the engine), the name, started or paused.
     */
    private void openLinkDialog(String url) {
        if (linkDialog != null && linkDialog.isShowing()) {
            linksWaiting.add(url);
            return;
        }
        LinkDialog dialog = new LinkDialog(stage, url, settings.downloadDir(), settings.addStartPaused());
        if (linkNameForCapture != null) {
            dialog.setNameForCapture(linkNameForCapture);
            linkNameForCapture = null;
        }
        linkDialog = dialog;
        Optional<LinkRequest> request = dialog.showAndWait();
        linkDialog = null;
        table.requestFocus();
        String next = linksWaiting.poll();
        if (next != null) Platform.runLater(() -> openLinkDialog(next));
        Engine e = engine;
        if (request.isEmpty() || e == null) return;
        Thread.ofVirtual().name("engine-link").start(() -> {
            try {
                Torrent added = e.addLink(request.get());
                Platform.runLater(() -> say("status.directAdded", added.name()));
            } catch (EngineException ex) {
                Platform.runLater(() -> setStatus(ex.getMessage()));
            }
        });
    }

    /**
     * Worker. A source that is ready: added at once when the setting says so, else inspected and
     * handed to the Add dialog on the FX thread.
     */
    private void addSource(
            Engine e, AddRequest.Source source, AddDialog.Via via, boolean withoutAsking, AddDefaults defaults)
            throws EngineException {
        if (withoutAsking) {
            try {
                Torrent added = session.add(e, defaults.withoutAsking(source));
                Platform.runLater(() -> say("status.added", added.name()));
            } catch (UnsafeContent.Refused refused) {
                reportFromWorker(EngineEvent.session(EngineEvent.Level.WARNING, refused.line()));
            }
            return;
        }
        TorrentPreview preview = source instanceof AddRequest.TorrentFile file ? e.inspect(file.bytes()) : null;
        Platform.runLater(() -> openDialog(source, preview, via));
    }

    /**
     * FX thread. A search result into the Add dialog: a magnet as it is, a {@code .torrent} link
     * fetched first, the status bar saying so meanwhile.
     */
    private void addFromSearch(SearchResult result) {
        Engine e = engine;
        if (e == null) {
            say("status.engineStarting");
            return;
        }
        String fetching = SearchAdd.fetchingText(result);
        if (!fetching.isEmpty()) setStatus(fetching);
        boolean withoutAsking = settings.addWithoutAsking();
        AddDefaults defaults = addDefaults();
        Thread.ofVirtual().name("search-add").start(() -> {
            try {
                AddRequest.Source source = session.resolve(SearchAdd.sourceOf(result, new TorrentFetch()::fetch));
                if (!fetching.isEmpty()) Platform.runLater(() -> say("status.fetched", result.name()));
                addSource(e, source, AddDialog.Via.SEARCH, withoutAsking, defaults);
            } catch (EngineException | IOException | RuntimeException ex) {
                String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                Platform.runLater(() -> setStatus(message));
            }
        });
    }

    /**
     * FX thread. An article into the Add dialog: its magnet as it is, its {@code .torrent} link
     * fetched first, the status bar saying so meanwhile.
     */
    private void addFromArticle(Article article) {
        Engine e = engine;
        if (e == null) {
            say("status.engineStarting");
            return;
        }
        String fetching = RssAdd.fetchingText(article);
        if (!fetching.isEmpty()) setStatus(fetching);
        boolean withoutAsking = settings.addWithoutAsking();
        AddDefaults defaults = addDefaults();
        Thread.ofVirtual().name("rss-add").start(() -> {
            try {
                AddRequest.Source source = session.resolve(RuleAdd.sourceOf(article, new TorrentFetch()::fetch));
                if (!fetching.isEmpty()) Platform.runLater(() -> say("status.fetched", article.displayTitle()));
                addSource(e, source, AddDialog.Via.RSS, withoutAsking, defaults);
            } catch (EngineException | IOException | RuntimeException ex) {
                String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                Platform.runLater(() -> setStatus(message));
            }
        });
    }

    /**
     * A magnet's metadata being fetched for the open dialog. The fetch starts on a worker and may
     * land after the dialog has closed, so whichever comes second cancels it; both happen off the
     * FX thread, since cancelling is an engine call.
     */
    private static final class FetchSlot {
        private Engine.@Nullable SwarmProbe fetch;
        private boolean closed;

        /** False, and the fetch cancelled, if the dialog closed first. */
        synchronized boolean set(Engine.SwarmProbe f) {
            if (closed) {
                f.cancel();
                return false;
            }
            fetch = f;
            return true;
        }

        synchronized Engine.@Nullable SwarmProbe get() {
            return closed ? null : fetch;
        }

        /** Cancelled: the dialog closed without adding. */
        synchronized void close() {
            Engine.SwarmProbe f = take();
            if (f != null) f.cancel();
        }

        /**
         * Added: the fetch, for {@link Engine#add(AddRequest, Engine.SwarmProbe)} to end and
         * take the peers from; null if there was none. A fetch that starts later is cancelled.
         */
        synchronized Engine.@Nullable SwarmProbe take() {
            closed = true;
            return fetch;
        }
    }

    /** The open dialog's fetch, for the poll thread to report peers to; null when there is none. */
    private volatile @Nullable FetchWatch fetchWatch;

    private record FetchWatch(FetchSlot slot, AddDialog dialog) {}

    /** FX thread. Dialogs that arrived while one was open, each opened when the one before closes. */
    private final List<Runnable> queuedDialogs = new ArrayList<>();

    /** FX thread. Shows the dialog and, if confirmed, adds on a worker. */
    private void openDialog(AddRequest.Source source, @Nullable TorrentPreview preview, AddDialog.Via via) {
        if (currentDialog != null) {
            // One dialog at a time: several files chosen at once open one after the other.
            queuedDialogs.add(() -> openDialog(source, preview, via));
            return;
        }
        AddDialog dialog = new AddDialog(stage, source, preview, via, addDefaults(), labels.categories());
        dialog.applyCapabilities(capabilities);
        dialog.offerTags(labels.tags());
        dialog.applySimple(simpleOn.get());
        Engine current = engine;
        if (current != null && capabilities.has(Engine.Capability.DEDUP)) {
            // The names from the latest poll, read when the line is drawn: an input that opens
            // the dialog at start arrives before the first poll, and each poll redraws the line.
            dialog.offerFromDisk(
                    current.contentIndex(),
                    com.torrenta.engine.DedupMode.byName(settings.addDedup()),
                    id -> lastSnapshot.stream()
                            .filter(t -> t.id().equals(id))
                            .map(Torrent::name)
                            .findFirst()
                            .orElse(id));
        }
        FetchSlot slot = new FetchSlot();
        if (preview == null && source instanceof AddRequest.Magnet magnet) startFetch(magnet, slot, dialog);
        else if (source instanceof AddRequest.TorrentFile file && preview != null)
            startProbe(file, preview, slot, dialog);
        currentDialog = dialog;
        Optional<AddDialog.Choice> choice = dialog.showAndWait();
        currentDialog = null;
        fetchWatch = null;
        focusList();
        if (!queuedDialogs.isEmpty()) Platform.runLater(queuedDialogs.remove(0));
        Engine e = engine;
        if (choice.isEmpty() || e == null) {
            Thread.ofVirtual().name("engine-fetch-cancel").start(slot::close);
            return;
        }
        AddDialog.Choice c = choice.get();
        AddRequest request = c.request();
        rememberLabels(request.labels());
        if (c.withoutAsking()) rememberAddDefaults(request);
        Thread.ofVirtual().name("engine-add").start(() -> {
            Engine.SwarmProbe fetch = slot.take();
            String outcome;
            try {
                // The files the dialog offered from disk, placed first: a copy can take a while.
                AddRequest placing = request;
                if ((c.dedupLinks() || c.dedupCopies())
                        && request.source() instanceof AddRequest.TorrentFile
                        && c.preview() != null)
                    placing = session.placeFound(e, request, c.preview(), c.dedupLinks(), c.dedupCopies());
                Torrent added = fetch == null ? e.add(placing) : e.add(placing, fetch);
                session.attachFollowing(e, added);
                outcome = tr("status.added", added.name());
                if (c.firstAndLastFirst()) {
                    TorrentLimits limits = e.limits(added.id());
                    e.setLimits(
                            added.id(),
                            new TorrentLimits(
                                    limits.downloadLimit(),
                                    limits.uploadLimit(),
                                    limits.maxConnections(),
                                    limits.maxUploads(),
                                    true));
                }
                if (c.filesLater()) {
                    outcome = tr("status.addedFilesLater", added.name());
                    String id = added.id();
                    Platform.runLater(() -> {
                        settings.setFilesToPick(id, true);
                        settings.saveLater();
                        pickFilesMarks.set(pickFilesMarks.get() + 1);
                    });
                }
            } catch (EngineException ex) {
                outcome = ex.getMessage();
            }
            String text = outcome;
            Platform.runLater(() -> setStatus(text));
        });
    }

    /** Worker: asks the engine for the magnet's metadata and hands the dialog the files. */
    private void startFetch(AddRequest.Magnet magnet, FetchSlot slot, AddDialog dialog) {
        Engine e = engine;
        if (capabilities.lacks(Engine.Capability.METADATA_FETCH)) {
            // A daemon lists a magnet's files once it has them; the dialog says so and adds blind.
            dialog.noFetch(tr("dialog.add.filesAfterAdd"));
            return;
        }
        if (e == null) {
            // Gone between the dialog opening and the fetch: a profile switch, a quit.
            Platform.runLater(() -> dialog.fetchFailed(tr("engine.error.notRunning")));
            return;
        }
        Thread.ofVirtual().name("engine-fetch").start(() -> {
            Engine.SwarmProbe fetch;
            try {
                fetch = e.probe(magnet, settings.addProbePrivate());
            } catch (EngineException ex) {
                Platform.runLater(() -> dialog.fetchFailed(ex.getMessage()));
                return;
            }
            if (!slot.set(fetch)) return;
            fetchWatch = new FetchWatch(slot, dialog);
            fetch.torrent().whenComplete((bytes, failure) -> {
                if (failure != null) {
                    if (!(failure instanceof java.util.concurrent.CancellationException)) {
                        Platform.runLater(() -> dialog.fetchFailed(
                                java.util.Objects.toString(failure.getMessage(), failure.toString())));
                    }
                    return;
                }
                // The alert thread: inspecting is a native call, so it moves to a worker.
                Thread.ofVirtual().name("engine-inspect").start(() -> {
                    try {
                        TorrentPreview preview = e.inspect(bytes);
                        AddRequest.TorrentFile file = new AddRequest.TorrentFile(bytes, magnet.uri());
                        Platform.runLater(() -> dialog.showFiles(file, preview));
                    } catch (EngineException ex) {
                        Platform.runLater(() -> dialog.fetchFailed(ex.getMessage()));
                    }
                });
            });
        });
    }

    /**
     * Worker: a {@code .torrent}'s own look at the swarm while the dialog is open, as a magnet's
     * fetch stays to look once its files are in. Not for a private torrent unless the setting lets
     * it (a private tracker counts the probe's announce), nor where the engine cannot look. A probe
     * that cannot start (the torrent is in the list already) leaves the line off; the dialog says
     * nothing about it, since the add itself will.
     */
    private void startProbe(AddRequest.TorrentFile file, TorrentPreview preview, FetchSlot slot, AddDialog dialog) {
        Engine e = engine;
        boolean privateToo = settings.addProbePrivate();
        if (e == null || capabilities.lacks(Engine.Capability.SWARM_PREVIEW) || (preview.isPrivate() && !privateToo))
            return;
        Thread.ofVirtual().name("engine-probe").start(() -> {
            Engine.SwarmProbe probe;
            try {
                probe = e.probe(file, privateToo);
            } catch (EngineException ex) {
                LOG.log(Level.FINE, "No swarm probe: " + ex.getMessage(), ex);
                return;
            }
            if (slot.set(probe)) fetchWatch = new FetchWatch(slot, dialog);
        });
    }

    /** "Next time, add with these settings without asking": the dialog's choices become the defaults. */
    private void rememberAddDefaults(AddRequest request) {
        settings.setAddWithoutAsking(true);
        settings.setAddStartPaused(request.startPaused());
        settings.setAddSequential(request.sequential());
        Optional<Path> categoryFolder =
                labels.category(request.labels().category()).flatMap(Category::path);
        AddDialog.folderToRemember(request.savePath(), settings.downloadDir(), categoryFolder)
                .ifPresent(settings::downloadDir);
        settings.saveLater();
        log.add(EngineEvent.info(null, "", tr("log.addWithoutAsking")));
    }

    /**
     * Opens the dialog's file tree for a torrent already in the list, to choose its files and start
     * it: the hook for a torrent added with "Add now, pick files when ready", which is marked with
     * {@link Settings#filesToPick} until this has been done. Any thread.
     */
    public void chooseFiles(String id) {
        Engine e = engine;
        if (e == null) return;
        Thread.ofVirtual().name("engine-detail").start(() -> {
            try {
                TorrentDetail d = e.detail(id);
                if (d.files().isEmpty()) {
                    Platform.runLater(() -> say("status.noFileList"));
                    return;
                }
                Torrent t = e.torrents().stream()
                        .filter(x -> x.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new EngineException(tr("status.noSuchTorrent", id)));
                List<TorrentPreview.FileEntry> files = d.files().stream()
                        .map(f -> new TorrentPreview.FileEntry(f.index(), f.path(), f.size()))
                        .toList();
                TorrentPreview preview = new TorrentPreview(
                        id,
                        t.name(),
                        files.stream().mapToLong(TorrentPreview.FileEntry::size).sum(),
                        files,
                        d.general().isPrivate(),
                        d.trackers().stream().map(TorrentDetail.Tracker::url).toList(),
                        "",
                        "",
                        0,
                        false,
                        false);
                Map<Integer, com.torrenta.engine.Priority> own = new java.util.HashMap<>();
                d.files().forEach(f -> own.put(f.index(), f.priority()));
                Platform.runLater(() -> openChooser(id, preview, own));
            } catch (EngineException ex) {
                Platform.runLater(() -> setStatus(ex.getMessage(), EngineEvent.Level.ERROR));
            }
        });
    }

    /** FX thread. The chooser for {@link #chooseFiles}; applies the priorities and starts it. */
    private void openChooser(String id, TorrentPreview preview, Map<Integer, com.torrenta.engine.Priority> own) {
        if (currentDialog != null) {
            queuedDialogs.add(() -> openChooser(id, preview, own));
            return;
        }
        AddDialog dialog = AddDialog.chooseFiles(stage, preview, own);
        currentDialog = dialog;
        Optional<AddDialog.Choice> choice = dialog.showAndWait();
        currentDialog = null;
        focusList();
        if (!queuedDialogs.isEmpty()) Platform.runLater(queuedDialogs.remove(0));
        Engine e = engine;
        if (choice.isEmpty() || e == null) return;
        AddRequest request = choice.get().request();
        settings.setFilesToPick(id, false);
        settings.saveLater();
        pickFilesMarks.set(pickFilesMarks.get() + 1);
        Thread.ofVirtual().name("engine-choose").start(() -> {
            String outcome;
            try {
                for (TorrentPreview.FileEntry f : preview.files()) {
                    com.torrenta.engine.Priority p =
                            request.filePriorities().getOrDefault(f.index(), com.torrenta.engine.Priority.NORMAL);
                    if (p != own.get(f.index())) e.setFilePriority(id, f.index(), p);
                }
                if (!request.startPaused()) e.resume(id);
                outcome = request.startPaused()
                        ? tr("status.filesChosen", preview.name())
                        : tr("status.started", preview.name());
            } catch (EngineException ex) {
                outcome = ex.getMessage();
            }
            String text = outcome;
            Platform.runLater(() -> setStatus(text));
        });
    }

    /** Opens the Create Torrent dialog, or brings the open one to the front; one at a time. */
    private void createTorrent() {
        Engine e = engine;
        if (e == null) {
            say("status.engineStarting");
            return;
        }
        if (createDialog == null || !createDialog.isShowing())
            createDialog = new CreateDialog(
                    stage, e, settings, capabilities.has(Engine.Capability.MUTABLE) ? publisher(e) : null);
        createDialog.show();
    }

    /** The session's publishing, for the Create dialog; each round refreshes what the commands know. */
    private CreateDialog.Publisher publisher(Engine e) {
        return new CreateDialog.Publisher() {
            @Override
            public String problem(String name) {
                return session.publicationProblem(name);
            }

            @Override
            public Path keysDir() {
                return session.keysDir();
            }

            @Override
            public Session.Published publish(String name, com.torrenta.engine.CreatedTorrent made)
                    throws EngineException, IOException {
                try {
                    return session.publish(e, name, made);
                } finally {
                    refreshPublications();
                }
            }

            @Override
            public Session.Published newVersion(String name, com.torrenta.engine.CreatedTorrent made)
                    throws EngineException, IOException {
                try {
                    return session.newVersion(e, name, made);
                } finally {
                    refreshPublications();
                }
            }
        };
    }

    /** The latest publications read asked for: an older read's answer, arriving late, is dropped (PERF-03). */
    private final java.util.concurrent.atomic.AtomicLong publicationsAsked =
            new java.util.concurrent.atomic.AtomicLong();

    /** Any thread: what this machine publishes, by the current version's id, read off the FX thread. */
    private void refreshPublications() {
        long mine = publicationsAsked.incrementAndGet();
        Thread.ofVirtual().name("publications").start(() -> {
            Map<String, com.torrenta.engine.Publication> byId = new java.util.HashMap<>();
            for (com.torrenta.engine.Publication p : session.publications())
                if (!p.torrentId().isEmpty()) byId.put(p.torrentId(), p);
            Platform.runLater(() -> {
                if (mine != publicationsAsked.get()) return; // a newer read is on its way
                publishedById = Map.copyOf(byId);
                publicationMarks.set(publicationMarks.get() + 1);
            });
        });
    }

    /** The publication of the one torrent selected, if it is a published one's current version. */
    private java.util.Optional<com.torrenta.engine.Publication> selectedPublication() {
        List<Torrent> selected = selectedTorrents();
        return selected.size() == 1
                ? java.util.Optional.ofNullable(
                        publishedById.get(selected.getFirst().id()))
                : java.util.Optional.empty();
    }

    /**
     * Torrent → New Version…: the Create dialog on the published torrent's content, publishing what
     * it makes under the same key as the next version.
     */
    private void newVersion() {
        java.util.Optional<com.torrenta.engine.Publication> p = selectedPublication();
        if (p.isEmpty()) return;
        Torrent t = selectedTorrents().getFirst();
        createTorrent();
        if (createDialog != null)
            createDialog.forNewVersion(p.get(), Path.of(t.savePath()).resolve(t.name()));
    }

    private void copyUpdatableLink() {
        selectedPublication().ifPresent(p -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(p.uri());
            Clipboard.getSystemClipboard().setContent(content);
            say("status.copied.updatableLink");
        });
    }

    private void addTorrentFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(tr("window.addFile.title"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(tr("window.addFile.filter"), "*.torrent"));
        List<java.io.File> files = chooser.showOpenMultipleDialog(stage);
        if (files != null) files.forEach(f -> addInput(f.getAbsolutePath()));
    }

    private void addMagnetLink() {
        javafx.scene.control.TextInputDialog prompt =
                new javafx.scene.control.TextInputDialog(clipboardCandidate().orElse(""));
        prompt.initOwner(stage);
        DialogPanes.styled(prompt.getDialogPane());
        prompt.setTitle(tr("window.addMagnet.title"));
        prompt.setHeaderText(tr("window.addMagnet.header"));
        prompt.setContentText(tr("window.addMagnet.link"));
        StockButtons.translate(prompt);
        prompt.getEditor().setPrefColumnCount(48);
        prompt.showAndWait().map(String::trim).filter(t -> !t.isEmpty()).ifPresent(this::addInput);
    }

    /** The clipboard's text if it is a magnet or a link to a .torrent. */
    private static Optional<String> clipboardCandidate() {
        try {
            String text = Clipboard.getSystemClipboard().getString();
            return Inputs.looksAddable(text) ? Optional.of(text.trim()) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private void offerClipboard() {
        // The welcome's card says it already, with the link's name.
        if (welcome != null && welcome.isVisible()) return;
        // The offer is a key to press; with Add from Clipboard on none, there is nothing to offer.
        String key = chordText("file.addFromClipboard");
        if (key.isEmpty()) return;
        clipboardCandidate().ifPresent(text -> {
            if (text.equals(lastClipboardOffer)) return;
            lastClipboardOffer = text;
            setStatus(
                    Inputs.classify(text) == Inputs.Kind.MAGNET
                            ? tr("status.clipboard.magnet", key)
                            : Inputs.isDirectLink(text)
                                    ? tr("status.clipboard.link", key)
                                    : tr("status.clipboard.torrent", key));
        });
    }

    private void addFromClipboard() {
        if (currentDialog != null) return;
        clipboardCandidate()
                .ifPresentOrElse(text -> addInput(text, AddDialog.Via.CLIPBOARD), () -> say("status.clipboardEmpty"));
    }

    private void onDragOver(DragEvent e) {
        Dragboard board = e.getDragboard();
        if (board.hasFiles() || (board.hasString() && Inputs.looksAddable(board.getString()))) {
            e.acceptTransferModes(TransferMode.COPY);
            welcome.setDragging(true);
        }
        e.consume();
    }

    private void onDragDropped(DragEvent e) {
        welcome.setDragging(false);
        Dragboard board = e.getDragboard();
        boolean taken = false;
        if (board.hasFiles()) {
            for (java.io.File file : board.getFiles()) {
                if (file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".torrent")) {
                    addInput(file.getAbsolutePath());
                    taken = true;
                }
            }
        } else if (board.hasString() && Inputs.looksAddable(board.getString())) {
            addInput(board.getString().trim());
            taken = true;
        }
        e.setDropCompleted(taken);
        e.consume();
    }

    /** Poll thread: one poll of the session's, drawn into the window and whatever it watches. */
    private void polled(Session.Poll poll) {
        Engine engine = poll.engine();
        // The session polls from the moment the engine is up; the window draws from engineReady.
        if (engine != this.engine) return;
        List<Torrent> snapshot = poll.torrents();
        Engine.Rates current = poll.rates();
        long nowSeconds = poll.nowSeconds();
        FetchWatch watch = fetchWatch;
        Engine.SwarmProbe fetch = watch == null ? null : watch.slot().get();
        if (watch != null && fetch != null) {
            if (!fetch.torrent().isDone()) {
                int peers = fetch.peers();
                Platform.runLater(() -> watch.dialog().showFetching(peers));
            } else {
                // The files are in and the fetch stays to look at the swarm, over the ticked files.
                Optional<SwarmPreview> swarm = fetch.swarm(watch.dialog().wantedFiles());
                Platform.runLater(() -> watch.dialog().showSwarm(swarm));
            }
        }
        PollWork work = PollWork.of(windowOnScreen, detailWanted, statsWanted);
        // What goes on with no window: the port clock, the interface watch (which rebinds), the
        // leak check (which pauses while exposed), the tray and the badge. The session has
        // already applied the share limits and filled the speed histories.
        Connectivity connectivity = engine.connectivity();
        long unproven = portClock.tick(connectivity, NetworkStatus.anyRunning(snapshot), nowSeconds);
        InterfaceWatch.State binding = watchInterface(engine, nowSeconds);
        Optional<NetworkStatus.Port> port = NetworkStatus.port(connectivity, unproven, binding);
        Optional<LeakView> leak = checkLeaks(engine, binding, connectivity.externalAddress(), snapshot, nowSeconds);
        Optional<String> dht = NetworkStatus.dht(connectivity, engine.stats().dhtNodes());
        Frame frame = new Frame(engine, snapshot, current, nowSeconds, port, dht, leak, exitChecking);
        lastFrame = frame;
        pushTray(TrayStatus.of(snapshot, current));
        pushBadge(BadgeState.of(snapshot, current.download()));
        // The counters are a copy of the last stats alert, cheap; still, only while someone looks.
        com.torrenta.engine.SessionStats stats = work.stats() ? engine.stats() : null;
        if (work.window()) {
            ticksDrawn.incrementAndGet();
            draw(engine, frame, stats, work.detail());
        } else {
            ticksSkipped.incrementAndGet();
            if (stats != null && statsWindowBuilt != null)
                Platform.runLater(() -> ifStatsBuilt(w -> w.update(stats, session.history(), nowSeconds)));
        }
    }

    /**
     * What one poll found, for the window to draw: kept as {@link #lastFrame} while nothing is on
     * screen, so the window can be drawn from it the moment it comes back.
     */
    private record Frame(
            Engine engine,
            List<Torrent> snapshot,
            Engine.Rates rates,
            long nowSeconds,
            Optional<NetworkStatus.Port> port,
            Optional<String> dht,
            Optional<LeakView> leak,
            boolean checking) {}

    /**
     * Poll thread: a frame into the window, with the detail pane's torrent and the free space read
     * now; both are read only to be drawn, so neither is read while the window is off screen.
     */
    private void draw(Engine engine, Frame f, com.torrenta.engine.@Nullable SessionStats stats, boolean withDetail) {
        TorrentDetail shown = withDetail ? fetchDetail(engine) : null;
        Optional<NetworkStatus.Free> space = freeSpace(f.nowSeconds());
        long nowSeconds = f.nowSeconds();
        Platform.runLater(() -> {
            rows.apply(f.snapshot(), nowSeconds);
            refreshSidebar(f.snapshot());
            showRates(f.rates(), nowSeconds);
            showNetwork(f.port(), f.dht(), space);
            showLeak(f.leak(), f.checking());
            applyDetail(shown, nowSeconds);
            if (stats != null) ifStatsBuilt(w -> w.update(stats, session.history(), nowSeconds));
        });
    }

    /** FX thread: the stage was shown, hidden, minimised or restored. */
    private void onScreenChanged() {
        boolean now = PollWork.onScreen(stage.isShowing(), stage.isIconified());
        boolean was = windowOnScreen;
        windowOnScreen = now;
        if (PollWork.catchUp(was, now)) {
            backOnScreenAt = System.nanoTime();
            drawNow();
        }
    }

    /**
     * FX thread. The window is back on screen: the latest poll drawn at once, not up to a second
     * later at the next one, with a fresh detail fetch. Run on the poll thread like {@link
     * #refreshDetailNow}, so it never overlaps a poll; requests made while one is queued share it.
     */
    private void drawNow() {
        if (!drawQueued.compareAndSet(false, true)) return;
        boolean queued = session.execute(() -> {
            drawQueued.set(false);
            Frame frame = lastFrame;
            Engine current = this.engine;
            // Nothing polled yet, or the poll of an engine a profile switch has since replaced.
            if (frame == null || current == null || frame.engine() != current) return;
            catchUps.incrementAndGet();
            draw(current, frame, statsWanted ? current.stats() : null, detailWanted);
            long asked = backOnScreenAt;
            Platform.runLater(() -> catchUpMillis = (System.nanoTime() - asked) / 1_000_000);
        });
        if (!queued) drawQueued.set(false); // stopping, or not started: no more polls of any kind
    }

    /** The poll's drawing as counted, for the capture hook. */
    public String pollDescription() {
        return "onScreen=" + windowOnScreen + " drawn=" + ticksDrawn.get() + " skipped=" + ticksSkipped.get()
                + " catchUps=" + catchUps.get() + " catchUpMs=" + catchUpMillis + " stats=" + statsWanted;
    }

    /**
     * Poll thread. The detail pane costs a status with the pieces bitfield, a call per file and
     * per peer; only for one shown torrent and only the parts its tab shows, and null for none or
     * for one gone between the selection and the poll.
     */
    private @Nullable TorrentDetail fetchDetail(Engine engine) {
        String id = detailWanted ? detailId : null;
        if (id == null) return null;
        try {
            return engine.detail(id, detailParts);
        } catch (EngineException e) {
            return null;
        }
    }

    /** FX thread. A detail snapshot into the pane, unless the selection has moved on since. */
    private void applyDetail(@Nullable TorrentDetail shown, long nowSeconds) {
        if (!detailWanted) return;
        String id = detailId;
        if (shown != null && id != null && shown.general().id().equals(id)) {
            TorrentRow row = rows.get(id);
            detail.showStreamWindow(session.streamWindow(id).orElse(null));
            detail.show(shown, row == null ? null : row.torrent(), row == null ? 0 : row.quietSeconds(), nowSeconds);
            detail.showSpeed(session.followed(id), nowSeconds);
        } else if (id == null) detail.clear();
    }

    /**
     * FX thread. The pane's torrent at once, not at the next tick: a click on a row (or showing the
     * pane) otherwise waited up to a whole poll for its first snapshot. Run on the poll thread, so
     * it never overlaps a poll; requests made while one is queued share it.
     */
    private void refreshDetailNow() {
        if (!detailWanted || detailId == null || !detailRefreshQueued.compareAndSet(false, true)) return;
        boolean queued = session.execute(() -> {
            detailRefreshQueued.set(false);
            Engine engine = this.engine;
            TorrentDetail shown = engine == null ? null : fetchDetail(engine);
            if (shown == null) return;
            long nowSeconds = System.currentTimeMillis() / 1000;
            Platform.runLater(() -> applyDetail(shown, nowSeconds));
        });
        if (!queued) detailRefreshQueued.set(false); // stopping, or not started: no more polls of any kind
    }

    /** FX thread. A graph's window chip was chosen: remembered, and the other graph follows. */
    private void rememberStatsWindow(int seconds) {
        settings.setStatsWindowSeconds(seconds);
        settings.saveLater();
        ifStatsBuilt(w -> w.graph().setWindow(seconds));
        detail.setSpeedWindow(seconds);
    }

    /** FX thread: a removed torrent takes its own share limit with it. */
    private void forgetOverride(String id) {
        if (settings.shareOverride(id).isEmpty()) return;
        settings.setShareOverride(id, null);
        settings.saveLater();
    }

    /**
     * Puts the detail pane under the list, beside it, or away, and remembers it: whether it shows
     * and where are two keys, so a collapse keeps the place. The divider of the place being left is
     * saved first, and the new place's comes back.
     */
    private void setDetailPlace(DetailPlace place) {
        javafx.scene.Node before = focusOwner();
        try {
            placeDetail(place);
        } finally {
            if (!place.shown()) focusBackFrom(detail, before);
        }
    }

    private void placeDetail(DetailPlace place) {
        rememberDivider();
        detailPlace = place;
        detailWanted = place.shown();
        detail.setVisible(place.shown());
        detail.setManaged(place.shown());
        detail.setBeside(place.beside());
        split.setOrientation(
                place.beside() ? javafx.geometry.Orientation.HORIZONTAL : javafx.geometry.Orientation.VERTICAL);
        if (place.shown()) {
            if (!split.getItems().contains(detail)) split.getItems().add(detail);
            split.setDividerPositions(dividerFromSettings());
            settings.setDetailSide(place.id());
            refreshDetailNow();
        } else {
            split.getItems().remove(detail);
        }
        settings.setDetailVisible(place.shown());
        settings.saveLater();
        if (detailItem != null) {
            detailItem.setSelected(place.shown());
            detailBottomItem.setSelected(
                    !DetailPlace.of(true, settings.detailSide()).beside());
        }
    }

    /** The place the settings describe, applied: at start, and when Settings changes it. */
    private void applyDetailPlace() {
        DetailPlace wanted = DetailPlace.of(settings.detailVisible(), settings.detailSide());
        if (wanted != detailPlace) setDetailPlace(wanted);
    }

    private void showDetail() {
        if (!detailPlace.shown()) setDetailPlace(DetailPlace.of(true, settings.detailSide()));
    }

    private void toggleDetail() {
        setDetailPlace(detailPlace.shown() ? DetailPlace.HIDDEN : DetailPlace.of(true, settings.detailSide()));
    }

    /** Under the list or beside it; a collapsed pane comes back in the other place. */
    private void switchDetailSide() {
        setDetailPlace(DetailPlace.of(true, settings.detailSide()).otherSide());
    }

    private static String dividerKey(DetailPlace place) {
        return place.beside() ? Settings.DETAIL_DIVIDER_RIGHT : Settings.DETAIL_DIVIDER;
    }

    /** The saved divider of the place the pane is in; see {@link DetailSplit} for what is not restored. */
    private double dividerFromSettings() {
        return detailPlace.divider(settings.raw(dividerKey(detailPlace)));
    }

    /**
     * The divider and the detail pane's tab. The divider only beside a list: while the empty
     * state stands in for it, the position is the layout's, not the person's (see DetailSplit).
     */
    private void rememberDivider() {
        dividerSettle.stop(); // a drag's pending save is this one
        if (split.getDividers().isEmpty() || !detailWanted) return;
        boolean changed = false;
        if (!rows.list().isEmpty()) {
            changed |= setIfChanged(
                    dividerKey(detailPlace),
                    String.format(java.util.Locale.ROOT, "%.3f", split.getDividerPositions()[0]));
        }
        changed |= setIfChanged(Settings.DETAIL_TAB, detail.rememberedTab());
        if (changed) {
            settings.saveLater();
            dividerSaves++;
        }
    }

    private boolean setIfChanged(String key, String value) {
        if (value.equals(settings.raw(key))) return false;
        settings.set(key, value);
        return true;
    }

    /**
     * A drag moves the divider every pixel, and each save is a file written on the FX thread: one
     * save once it has held still, as {@link ColumnMemory#watch} does for the columns. A quit, a
     * hide or a change of place saves at once and cancels it.
     */
    private final javafx.animation.PauseTransition dividerSettle = settle(this::rememberDivider);

    /** Saves {@link #rememberDivider} made, for the capture hook's {@code divider=} line. */
    private int dividerSaves;

    private static javafx.animation.PauseTransition settle(Runnable then) {
        var pause = new javafx.animation.PauseTransition(javafx.util.Duration.millis(500));
        pause.setOnFinished(e -> then.run());
        return pause;
    }

    /**
     * Any thread, idempotent. Before the engine stops: a poll of a stopped engine sees no
     * torrents, and the sidebar would take that for the choices' entries having gone.
     */
    public void stopPolling() {
        // A poll in flight finishes before the engine is stopped behind it; the engine's own lock
        // guards that too, this just keeps the quit orderly.
        session.stop();
    }

    // ---- commands -------------------------------------------------------------------------------

    /** An engine action on one torrent. */
    private interface TorrentAction {
        void apply(Engine engine, Torrent torrent) throws EngineException;
    }

    /** An action on one torrent that hands back how to take it back; null when there is nothing to. */
    private interface UndoableAction {
        UndoStack.@Nullable Undo apply(Engine engine, Torrent torrent) throws EngineException;
    }

    /** What can be taken back; Shortcut+Z, Torrent → Undo, and the status bar's Undo. */
    private final UndoStack undoStack = new UndoStack();

    /** The status bar's Undo, shown for {@link UndoStack#OFFER_MS} after something undoable. */
    private final ActionLabel undoOffer = new ActionLabel();

    private final javafx.animation.PauseTransition undoOfferTimeout =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(UndoStack.OFFER_MS));

    /** Something to undo is kept: Torrent → Undo is live. */
    private final javafx.beans.property.BooleanProperty canUndo = new javafx.beans.property.SimpleBooleanProperty();

    /**
     * {@link #onTorrents}, keeping how to take each back: once the worker is done, the inverses
     * become one undo entry under the outcome's words, taken back newest first.
     */
    private void onTorrentsUndoable(String verb, List<Torrent> targets, UndoableAction action) {
        if (targets.isEmpty() || engine == null) return;
        Engine e = engine;
        Thread.ofVirtual().name("engine-action").start(() -> {
            int done = 0;
            List<String> failures = new ArrayList<>();
            List<UndoStack.Undo> inverses = new ArrayList<>();
            for (Torrent t : targets) {
                try {
                    UndoStack.Undo inverse = action.apply(e, t);
                    if (inverse != null) inverses.add(inverse);
                    done++;
                } catch (EngineException ex) {
                    failures.add(ex.getMessage());
                }
            }
            String text = Actions.outcome(verb, done, failures);
            Platform.runLater(() -> {
                setStatus(text);
                if (!inverses.isEmpty())
                    remember(text, engine -> {
                        List<String> refused = new ArrayList<>();
                        for (UndoStack.Undo inverse : inverses.reversed()) {
                            try {
                                inverse.run(engine);
                            } catch (EngineException ex) {
                                refused.add(ex.getMessage());
                            }
                        }
                        if (!refused.isEmpty()) throw new EngineException(String.join("; ", refused));
                    });
            });
        });
    }

    /** A typed command's row is always live: what it can act on is said in its words, not by greying. */
    private static final ObservableBooleanValue TYPED_ENABLED = new ReadOnlyBooleanWrapper(true);

    /**
     * The palette's row for a command typed with what it takes ({@code set-category Films}): what it
     * does and what it acts on, or what does not read; empty when the text names no such command.
     */
    private Optional<Command> typedCommand(String text) {
        return OmniCommand.parse(text).map(parsed -> switch (parsed) {
            case OmniCommand.Problem problem ->
                new Command(
                        "omni",
                        problem.message(),
                        null,
                        "",
                        TYPED_ENABLED,
                        () -> setStatus(problem.message(), EngineEvent.Level.WARNING));
            case OmniCommand.Ready ready -> {
                boolean filtering = !omnibox.chips().isEmpty();
                List<Torrent> targets = Actions.targets(
                        selectedTorrents(),
                        filtered.stream().map(TorrentRow::torrent).toList(),
                        filtering);
                String what = filtering
                        ? tr("omni.targets.matching", targets.size())
                        : tr("omni.targets.selected", targets.size());
                yield new Command(
                        "omni",
                        tr("omni.row", ready.command().describe(), what),
                        null,
                        "",
                        TYPED_ENABLED,
                        () -> runTyped(ready.command(), targets));
            }
        });
    }

    /**
     * FX thread. A typed command on its targets, undoable where the menu's own command is: asked
     * about first only when it removes what the engine cannot put back (CONF-07).
     */
    private void runTyped(OmniCommand command, List<Torrent> all) {
        boolean torrentsOnly =
                switch (command.verb()) {
                    case RECHECK, REANNOUNCE, SEQUENTIAL, QUEUE, LIMIT_UP -> true;
                    default -> false;
                };
        List<Torrent> targets = torrentsOnly ? Actions.torrentsOnly(all) : all;
        if (targets.isEmpty()) {
            setStatus(tr("omni.nothing"));
            return;
        }
        Engine.Capability needs =
                switch (command.verb()) {
                    case SEQUENTIAL -> Engine.Capability.SEQUENTIAL_DOWNLOAD;
                    case QUEUE -> Engine.Capability.QUEUE_ORDER;
                    case SET_LOCATION -> Engine.Capability.MOVE_STORAGE;
                    default -> null;
                };
        if (needs != null && capabilities.lacks(needs)) {
            setStatus(tr("omni.unsupported", command.verb().word()), EngineEvent.Level.WARNING);
            return;
        }
        if (command.verb() == OmniCommand.Verb.REMOVE) {
            if (command.asks(capabilities.has(Engine.Capability.UNDO_REMOVE))
                    && !RemoveConfirm.ask(
                            stage,
                            tr("common.remove"),
                            Actions.removeQuestion(targets.size(), false),
                            tr("common.remove"))) return;
            removeTorrents(targets, false);
            return;
        }
        String text = command.text();
        switch (command.verb()) {
            case SET_CATEGORY -> {
                rememberLabels(new TorrentLabels(text, List.of()));
                onTorrentsUndoable(tr("actions.verb.filedUnder", text), targets, (e, t) -> {
                    String was = e.category(t.id());
                    e.setCategory(t.id(), text);
                    return engine -> engine.setCategory(t.id(), was);
                });
            }
            case ADD_TAG, REMOVE_TAG -> {
                boolean add = command.verb() == OmniCommand.Verb.ADD_TAG;
                if (add) rememberLabels(new TorrentLabels("", List.of(text)));
                onTorrentsUndoable(tr("actions.verb.tagsSet"), targets, (e, t) -> {
                    List<String> was = List.copyOf(e.tags(t.id()));
                    List<String> tags = new ArrayList<>(was);
                    if (add && !tags.contains(text)) tags.add(text);
                    if (!add) tags.remove(text);
                    e.setTags(t.id(), tags);
                    return engine -> engine.setTags(t.id(), was);
                });
            }
            case SET_LOCATION ->
                onTorrentsUndoable(tr("actions.verb.moving", text), targets, (e, t) -> {
                    String was = t.savePath();
                    e.moveStorage(t.id(), text, true);
                    return engine -> engine.moveStorage(t.id(), was, true);
                });
            case LIMIT_DOWN, LIMIT_UP -> {
                boolean down = command.verb() == OmniCommand.Verb.LIMIT_DOWN;
                int rate = (int) command.bytes();
                onTorrentsUndoable(tr("actions.verb.limitsSet"), targets, (e, t) -> {
                    TorrentLimits was = e.limits(t.id());
                    e.setLimits(
                            t.id(),
                            new TorrentLimits(
                                    down ? rate : was.downloadLimit(),
                                    down ? was.uploadLimit() : rate,
                                    was.maxConnections(),
                                    was.maxUploads(),
                                    was.firstAndLastFirst()));
                    return engine -> engine.setLimits(t.id(), was);
                });
            }
            case SEQUENTIAL ->
                onTorrents(
                        command.on() ? tr("actions.verb.sequentialOn") : tr("actions.verb.sequentialOff"),
                        targets,
                        (e, t) -> e.setSequential(t.id(), command.on()));
            case QUEUE -> queueMove(Objects.requireNonNull(command.move(), "a queue command has its move"), targets);
            case PAUSE -> pauseOrResume(true, targets);
            case RESUME -> pauseOrResume(false, targets);
            case RECHECK -> onTorrents(tr("actions.verb.rechecking"), targets, (e, t) -> e.recheck(t.id()));
            case REANNOUNCE -> onTorrents(tr("actions.verb.reannounced"), targets, (e, t) -> e.reannounce(t.id()));
            case REMOVE -> {
                // Asked and done above.
            }
        }
    }

    /** FX thread. Keeps an undo, and offers it in the status bar for ten seconds. */
    private void remember(String label, UndoStack.Undo undo) {
        undoStack.push(label, System.currentTimeMillis(), undo);
        canUndo.set(true);
        undoOffer.setVisible(true);
        undoOfferTimeout.playFromStart();
    }

    /** Shortcut+Z: the newest undo, taken back on a worker; the status bar says how it went. */
    private void undoNewest() {
        Engine e = engine;
        java.util.Optional<UndoStack.Entry> entry = undoStack.take(System.currentTimeMillis());
        canUndo.set(undoStack.newest(System.currentTimeMillis()).isPresent());
        undoOffer.setVisible(false);
        if (entry.isEmpty()) {
            say("status.undo.nothing");
            return;
        }
        if (e == null) {
            say("status.engineStarting");
            return;
        }
        String label = entry.get().label();
        Thread.ofVirtual().name("engine-undo").start(() -> {
            try {
                entry.get().undo().run(e);
                Platform.runLater(() -> say("status.undo.done", label));
            } catch (EngineException ex) {
                Platform.runLater(() -> say("status.undo.failed", label, ex.getMessage()));
            }
        });
    }

    private List<Torrent> selectedTorrents() {
        return table.getSelectionModel().getSelectedItems().stream()
                .map(TorrentRow::torrent)
                .toList();
    }

    /** The selection's torrents, its downloads from links left out ({@link Actions#torrentsOnly}). */
    private List<Torrent> torrentsSelected() {
        return Actions.torrentsOnly(selectedTorrents());
    }

    /** Applies an action to every selected torrent on a worker; the status bar gets the tally. */
    private void onSelection(String verb, TorrentAction action) {
        onTorrents(verb, selectedTorrents(), action);
    }

    private void onTorrents(String verb, List<Torrent> targets, TorrentAction action) {
        List<Torrent> selected = targets;
        if (selected.isEmpty() || engine == null) return;
        Engine e = engine;
        Thread.ofVirtual().name("engine-action").start(() -> {
            int done = 0;
            List<String> failures = new ArrayList<>();
            for (Torrent t : selected) {
                try {
                    action.apply(e, t);
                    done++;
                } catch (EngineException ex) {
                    failures.add(ex.getMessage());
                }
            }
            String text = Actions.outcome(verb, done, failures);
            Platform.runLater(() -> setStatus(text));
        });
    }

    private void togglePause() {
        List<Torrent> selected = selectedTorrents();
        pauseOrResume(!Actions.shouldResume(selected), selected);
    }

    /**
     * Pauses or resumes the targets, undoable: the undo resumes what this paused, or pauses what
     * this resumed, and leaves alone a torrent that was that way already. A torrent that had been
     * force-started comes back to the queue, since a snapshot does not say it was forced.
     */
    private void pauseOrResume(boolean pausing, List<Torrent> targets) {
        onTorrentsUndoable(pausing ? tr("actions.verb.paused") : tr("actions.verb.resumed"), targets, (e, t) -> {
            String id = t.id();
            if (pausing) e.pause(id);
            else e.resume(id);
            if (t.paused() == pausing) return null;
            return pausing ? eng -> eng.resume(id) : eng -> eng.pause(id);
        });
    }

    /**
     * Super seeding on the complete torrents of the selection (it means nothing for one still
     * downloading): on unless every one of them has it already.
     */
    private void toggleSuperSeeding() {
        List<Torrent> seeds = Actions.superSeedTargets(torrentsSelected());
        if (seeds.isEmpty()) {
            say("status.superSeed.none");
            return;
        }
        boolean on = Actions.shouldEnableSuperSeeding(seeds);
        onTorrents(
                on ? tr("actions.verb.superSeedOn") : tr("actions.verb.superSeedOff"),
                seeds,
                (e, t) -> e.setSuperSeeding(t.id(), on));
    }

    private void toggleSequential() {
        List<Torrent> targets = torrentsSelected();
        boolean on = Actions.shouldEnableSequential(targets);
        onTorrents(
                on ? tr("actions.verb.sequentialOn") : tr("actions.verb.sequentialOff"),
                targets,
                (e, t) -> e.setSequential(t.id(), on));
    }

    private void remove(boolean deleteFiles) {
        List<Torrent> selected = selectedTorrents();
        if (selected.isEmpty()) return;
        Engine e = engine;
        boolean toTrash = deleteFiles && e != null && session.removesToTrash(e);
        // What Undo takes back asks nothing (CONF-07): the status bar offers Undo, Shortcut+Z too.
        if (!Actions.removeAsks(deleteFiles, capabilities.has(Engine.Capability.UNDO_REMOVE))) {
            removeTorrents(selected, false);
            return;
        }
        boolean yes = RemoveConfirm.ask(
                stage,
                !deleteFiles
                        ? tr("common.remove")
                        : toTrash ? tr("window.remove.header.trash") : tr("window.remove.header.delete"),
                Actions.removeQuestion(selected.size(), deleteFiles, toTrash),
                !deleteFiles
                        ? tr("common.remove")
                        : toTrash ? tr("window.remove.button.trash") : tr("window.remove.button.delete"));
        if (!yes) return;
        removeTorrents(selected, deleteFiles);
    }

    /** The removal itself, the question asked already: undoable where the engine can take it back. */
    private void removeTorrents(List<Torrent> selected, boolean deleteFiles) {
        if (!deleteFiles && capabilities.has(Engine.Capability.UNDO_REMOVE)) {
            // Taken out whole, so Shortcut+Z can put each back as it was; its own share limit too.
            onTorrentsUndoable(tr("actions.verb.removed"), selected, (e, t) -> {
                java.util.Optional<ShareLimit> override = settings.shareOverride(t.id());
                Engine.Detached detached = e.detach(t.id());
                Platform.runLater(() -> forgetOverride(t.id()));
                return engine -> {
                    engine.reattach(detached);
                    override.ifPresent(limit -> Platform.runLater(() -> {
                        settings.setShareOverride(detached.id(), limit);
                        settings.saveLater();
                    }));
                };
            });
            return;
        }
        onSelection(tr("actions.verb.removed"), (e, t) -> {
            if (deleteFiles) session.removeWithFiles(e, t);
            else e.remove(t.id(), false);
            Platform.runLater(() -> forgetOverride(t.id()));
        });
    }

    /**
     * Torrent → Limits…: the first selected torrent's limits are read on a worker, the dialog edits
     * them, and Apply writes them to every selected torrent. The share override is the window's,
     * kept in the settings file beside the torrent's id.
     */
    private void editLimits() {
        List<Torrent> selected = selectedTorrents();
        if (selected.isEmpty() || engine == null || (limitsDialog != null && limitsDialog.isShowing())) return;
        Engine e = engine;
        Torrent first = selected.get(0);
        Thread.ofVirtual().name("engine-limits").start(() -> {
            TorrentLimits current;
            try {
                current = e.limits(first.id());
            } catch (EngineException ex) {
                Platform.runLater(() -> setStatus(ex.getMessage(), EngineEvent.Level.ERROR));
                return;
            }
            Platform.runLater(() -> {
                String subject = selected.size() == 1 ? first.name() : tr("window.torrentsCount", selected.size());
                LimitsDialog dialog = new LimitsDialog(
                        stage,
                        subject,
                        current,
                        settings.shareOverride(first.id()).orElse(null),
                        settings.shareLimit(),
                        first.size() > 0);
                dialog.applyCapabilities(capabilities);
                limitsDialog = dialog;
                Optional<LimitsDialog.Result> result = dialog.showAndWait();
                limitsDialog = null;
                if (result.isEmpty()) return;
                for (Torrent t : selected)
                    settings.setShareOverride(t.id(), result.get().shareOverride());
                settings.saveLater();
                onSelection(
                        tr("actions.verb.limitsSet"),
                        (eng, t) -> eng.setLimits(t.id(), result.get().limits()));
            });
        });
    }

    /** Torrent → Queue → …: every selected torrent, in the order that keeps their order ({@link QueueOrder}). */
    private void queueMove(Engine.QueueMove move) {
        queueMove(move, torrentsSelected());
    }

    /**
     * Moves the targets in the queue, in the order that keeps theirs ({@link QueueOrder#plan}), on
     * a worker. The undo puts the whole queue back in the order it had before ({@link
     * QueueOrder#restore}): moving each torrent back alone would shift the others again.
     */
    private void queueMove(Engine.QueueMove move, List<Torrent> targets) {
        List<Torrent> planned = QueueOrder.plan(Actions.torrentsOnly(targets), move);
        if (planned.isEmpty() || engine == null) return;
        String verb =
                switch (move) {
                    case TOP -> tr("actions.verb.queueTop");
                    case UP -> tr("actions.verb.queueUp");
                    case DOWN -> tr("actions.verb.queueDown");
                    case BOTTOM -> tr("actions.verb.queueBottom");
                };
        Engine e = engine;
        Thread.ofVirtual().name("engine-action").start(() -> {
            List<String> before = QueueOrder.order(e.torrents());
            int done = 0;
            List<String> failures = new ArrayList<>();
            for (Torrent t : planned) {
                try {
                    e.queueMove(t.id(), move);
                    done++;
                } catch (EngineException ex) {
                    failures.add(ex.getMessage());
                }
            }
            String text = Actions.outcome(verb, done, failures);
            boolean moved = done > 0;
            Platform.runLater(() -> {
                setStatus(text);
                if (moved)
                    remember(text, eng -> {
                        for (QueueOrder.Step step : QueueOrder.restore(before, QueueOrder.order(eng.torrents())))
                            eng.setQueuePosition(step.id(), step.position());
                    });
            });
        });
    }

    /** Torrent → Set Location…: one folder for the whole selection; the engine moves on its own thread. */
    private void setLocation() {
        if (selectedTorrents().isEmpty()) return;
        Platform.runLater(this::showLocationDialog);
    }

    private void showLocationDialog() {
        List<Torrent> selected = selectedTorrents();
        if (selected.isEmpty() || (locationDialog != null && locationDialog.isShowing())) return;
        Torrent first = selected.get(0);
        String subject = selected.size() == 1 ? first.name() : tr("window.torrentsCount", selected.size());
        // The free-space line weighs the whole selection; unknown while a magnet has no metadata.
        long wanted = selected.stream().anyMatch(t -> t.size() <= 0)
                ? -1
                : selected.stream().mapToLong(Torrent::size).sum();
        LocationDialog dialog = new LocationDialog(stage, subject, first.savePath(), wanted);
        dialog.applyCapabilities(capabilities);
        if (locationForCapture != null) {
            dialog.setPathForCapture(locationForCapture);
            locationForCapture = null;
        }
        locationDialog = dialog;
        Optional<LocationDialog.Result> result = dialog.showAndWait();
        locationDialog = null;
        table.requestFocus();
        if (result.isEmpty()) return;
        String path = result.get().path();
        boolean moveFiles = result.get().moveFiles();
        onTorrentsUndoable(tr("actions.verb.moving", path), selected, (e, t) -> {
            String was = t.savePath();
            e.moveStorage(t.id(), path, moveFiles);
            // Back where it was, the same way: the files moved back, or the torrent pointed back.
            return engine -> engine.moveStorage(t.id(), was, moveFiles);
        });
    }

    // ---- categories and tags --------------------------------------------------------------------

    /** FX thread. A category or tags typed somewhere new get into the store, so the sidebar lists them. */
    private void rememberLabels(TorrentLabels l) {
        try {
            if (!l.category().isEmpty() && labels.category(l.category()).isEmpty())
                labels.putCategory(new Category(l.category()));
            labels.addTags(l.tags());
        } catch (IOException e) {
            say("status.labelsWriteFailed", labels.dir(), e.getMessage());
        }
        refreshSidebar(rows.list().stream().map(TorrentRow::torrent).toList());
    }

    /** Files the selection under the category (empty for none), on a worker. */
    private void setCategory(String name) {
        rememberLabels(new TorrentLabels(name, List.of()));
        String verb = name.isEmpty() ? tr("actions.verb.categoryCleared") : tr("actions.verb.filedUnder", name);
        onTorrentsUndoable(verb, selectedTorrents(), (e, t) -> {
            String was = e.category(t.id());
            e.setCategory(t.id(), name);
            return engine -> engine.setCategory(t.id(), was);
        });
    }

    /**
     * Torrent → Set Category… from the palette: a choice of the categories, None, or a new one.
     * Opened on the next pulse, as every modal here is: a nested event loop cannot start inside
     * an animation or layout pass, and the capture hook runs commands from one.
     */
    private void chooseCategory() {
        if (selectedTorrents().isEmpty()) return;
        Platform.runLater(this::showCategoryChoice);
    }

    /** Ctrl+Shift+G: the chooser, when the command is live and no Add dialog is up. */
    private void chooseCategoryByChord() {
        if (currentDialog != null || !command("torrent.setCategory").enabled().get()) return;
        chooseCategory();
    }

    private void showCategoryChoice() {
        if (selectedTorrents().isEmpty() || (promptDialog != null && promptDialog.isShowing())) return;
        String noneChoice = noneChoice();
        String newChoice = newChoice();
        List<String> choices = new ArrayList<>();
        choices.add(noneChoice);
        for (Category c : labels.categories()) choices.add(c.name());
        choices.add(newChoice);
        String current = selectedTorrents().get(0).category();
        pick(tr("window.category.header"), choices, s -> s, current.isEmpty() ? noneChoice : current, answer -> {
            if (answer.equals(newChoice)) newCategory();
            else setCategory(answer.equals(noneChoice) ? "" : answer);
        });
    }

    /** The "no category" entry of the choice and the submenu; read at use, since the language is chosen at start. */
    private static String noneChoice() {
        return tr("common.none");
    }

    /** The "make a new category" entry of the choice and the submenu. */
    private static String newChoice() {
        return tr("window.category.new");
    }

    /** Asks for a name, makes the category, files the selection under it. */
    private void newCategory() {
        Platform.runLater(this::showNewCategoryPrompt);
    }

    private void showNewCategoryPrompt() {
        if (promptDialog != null && promptDialog.isShowing()) return;
        javafx.scene.control.TextInputDialog prompt = new javafx.scene.control.TextInputDialog();
        prompt.initOwner(stage);
        DialogPanes.styled(prompt.getDialogPane());
        prompt.setTitle(tr("window.newCategory.title"));
        prompt.setHeaderText(tr("window.newCategory.header"));
        prompt.setContentText(tr("window.newCategory.name"));
        StockButtons.translate(prompt);
        promptDialog = prompt;
        Optional<String> name = prompt.showAndWait().map(String::trim).filter(n -> !n.isEmpty());
        promptDialog = null;
        name.ifPresent(this::setCategory);
    }

    /** Torrent → Edit Tags…: the dialog over the selection's tags, applied to each torrent's own. */
    private void editTags() {
        if (selectedTorrents().isEmpty()) return;
        Platform.runLater(this::showTagsDialog);
    }

    private void showTagsDialog() {
        List<Torrent> selected = selectedTorrents();
        if (selected.isEmpty() || (tagsDialog != null && tagsDialog.isShowing())) return;
        String subject = selected.size() == 1 ? selected.get(0).name() : tr("window.torrentsCount", selected.size());
        TagsDialog dialog = new TagsDialog(
                stage,
                subject,
                labels.tags(),
                selected.stream().map(Torrent::tags).toList());
        tagsDialog = dialog;
        Optional<TagsDialog.Result> result = dialog.showAndWait();
        tagsDialog = null;
        table.requestFocus();
        if (result.isEmpty()) return;
        rememberLabels(new TorrentLabels("", result.get().add()));
        onTorrentsUndoable(tr("actions.verb.tagsSet"), selected, (e, t) -> {
            List<String> was = List.copyOf(e.tags(t.id()));
            List<String> tags = new ArrayList<>(was);
            tags.removeAll(result.get().remove());
            tags.addAll(result.get().add());
            e.setTags(t.id(), tags);
            return engine -> engine.setTags(t.id(), was);
        });
    }

    /** The torrents carrying a category or a tag, as the rows have them now. */
    private List<Torrent> carrying(SidebarFilter filter) {
        return rows.list().stream()
                .map(TorrentRow::torrent)
                .filter(filter::matches)
                .toList();
    }

    /** What the Settings page tells the window; the engine is told on a worker. */
    private final class LabelsHost implements SettingsWindow.LabelsHost {
        @Override
        public void labelsChanged() {
            refreshSidebar(rows.list().stream().map(TorrentRow::torrent).toList());
        }

        @Override
        public void categoryDeleted(String name) {
            onTorrents(
                    tr("actions.verb.categoryCleared"),
                    carrying(SidebarFilter.category(name)),
                    (e, t) -> e.setCategory(t.id(), ""));
            labelsChanged();
        }

        @Override
        public void tagDeleted(String name) {
            onTorrents(tr("actions.verb.tagRemoved"), carrying(SidebarFilter.tag(name)), (e, t) -> {
                List<String> tags = new ArrayList<>(e.tags(t.id()));
                tags.remove(name);
                e.setTags(t.id(), tags);
            });
            labelsChanged();
        }
    }

    // ---- sidebar --------------------------------------------------------------------------------

    /** FX thread. The sidebar's entries and counts from the store and this snapshot. */
    private void refreshSidebar(List<Torrent> snapshot) {
        lastSnapshot = snapshot;
        // An open Add dialog's files-on-disk line follows the index and the names, which the
        // first polls after a start are still filling in.
        if (currentDialog != null) currentDialog.refreshFromDisk();
        sidebar.update(
                sidebarViews(java.time.Instant.now().getEpochSecond()),
                labels.categories().stream().map(Category::name).toList(),
                labels.tags(),
                snapshot);
    }

    /**
     * The saved views as the sidebar lists them, each query read with this clock. Parsed again
     * when the settings' list changed (one instance per change) or a minute passed, for the terms
     * that read the clock ({@code added<1d}); every tick re-parsed every view before.
     */
    private List<SidebarEntries.View> sidebarViews(long now) {
        List<com.torrenta.store.SavedView> views = settings.savedViews();
        if (views == sidebarViewsFrom && now - sidebarViewsAt < 60) return sidebarViewsParsed;
        sidebarViewsParsed = views.stream()
                .map(v -> new SidebarEntries.View(v.slug(), v.name(), FilterQuery.parse(v.query(), now)))
                .toList();
        sidebarViewsFrom = views;
        sidebarViewsAt = now;
        return sidebarViewsParsed;
    }

    private @Nullable List<com.torrenta.store.SavedView> sidebarViewsFrom;
    private List<SidebarEntries.View> sidebarViewsParsed = List.of();
    private long sidebarViewsAt;

    /** The n-th saved view (1 first), chosen; nothing when there are fewer. */
    private void chooseSavedView(int n) {
        // The views live in the sidebar, which Simple mode takes away.
        if (simpleOn.get()) return;
        List<com.torrenta.store.SavedView> views = settings.savedViews();
        if (n < 1 || n > views.size()) return;
        chooseFilter(SidebarFilter.view(views.get(n - 1).slug()));
    }

    /**
     * Save Filter as View (Shortcut+S): the omnibox's query kept under a name asked for, the view
     * then chosen and the box emptied, so the list stays as it was while the filter moves into
     * the sidebar.
     */
    private void saveView() {
        String query = omnibox.query().strip();
        if (query.isEmpty() || (promptDialog != null && promptDialog.isShowing())) return;
        // On the next pulse: a nested event loop cannot start inside an animation or layout pass.
        Platform.runLater(() -> {
            javafx.scene.control.TextInputDialog prompt = new javafx.scene.control.TextInputDialog(query);
            prompt.initOwner(stage);
            DialogPanes.styled(prompt.getDialogPane());
            prompt.setTitle(tr("window.saveView.title"));
            prompt.setHeaderText(tr("window.saveView.header", query));
            StockButtons.translate(prompt);
            prompt.getEditor().setPrefColumnCount(32);
            String typed = saveViewForCapture;
            saveViewForCapture = null;
            if (typed != null) {
                Platform.runLater(() -> {
                    prompt.getEditor().setText(typed);
                    StockButtons.okButton(prompt).fire();
                });
            }
            promptDialog = prompt;
            prompt.showAndWait()
                    .map(String::strip)
                    .filter(name -> !name.isEmpty())
                    .ifPresent(name -> {
                        List<com.torrenta.store.SavedView> views =
                                com.torrenta.store.SavedView.added(settings.savedViews(), name, query);
                        settings.setSavedViews(views);
                        settings.saveLater();
                        setOmnibox(Omnibox.EMPTY);
                        refreshSidebar(lastSnapshot);
                        chooseFilter(SidebarFilter.view(views.getLast().slug()));
                        say("status.viewSaved", name);
                    });
        });
    }

    /** The sidebar's menu on a view: Rename…, Use the Current Filter, Delete…; by slug. */
    private final class ViewActions implements Sidebar.ViewActions {
        @Override
        public void rename(String slug) {
            com.torrenta.store.SavedView view = savedView(slug);
            if (view == null || (promptDialog != null && promptDialog.isShowing())) return;
            Platform.runLater(() -> {
                javafx.scene.control.TextInputDialog prompt = new javafx.scene.control.TextInputDialog(view.name());
                prompt.initOwner(stage);
                DialogPanes.styled(prompt.getDialogPane());
                prompt.setTitle(tr("window.renameView.title"));
                prompt.setHeaderText(tr("window.renameView.header", view.name()));
                StockButtons.translate(prompt);
                promptDialog = prompt;
                prompt.showAndWait()
                        .map(String::strip)
                        .filter(name -> !name.isEmpty() && !name.equals(view.name()))
                        .ifPresent(name ->
                                changeViews(com.torrenta.store.SavedView.renamed(settings.savedViews(), slug, name)));
            });
        }

        @Override
        public void useCurrentFilter(String slug) {
            String query = omnibox.query().strip();
            if (savedView(slug) == null || query.isEmpty()) return;
            changeViews(com.torrenta.store.SavedView.requeried(settings.savedViews(), slug, query));
            setOmnibox(Omnibox.EMPTY);
            chooseFilter(SidebarFilter.view(slug));
        }

        @Override
        public boolean canUseCurrentFilter() {
            return filterSaveable.get();
        }

        @Override
        public void delete(String slug) {
            com.torrenta.store.SavedView view = savedView(slug);
            if (view == null) return;
            Platform.runLater(() -> {
                if (!RemoveConfirm.ask(stage, RemoveConfirm.Kind.VIEW, view.name())) return;
                changeViews(com.torrenta.store.SavedView.removed(settings.savedViews(), slug));
            });
        }
    }

    private com.torrenta.store.@Nullable SavedView savedView(String slug) {
        return settings.savedViews().stream()
                .filter(v -> v.slug().equals(slug))
                .findFirst()
                .orElse(null);
    }

    /** The views replaced, saved, and the sidebar and the list told: a deleted view's choice clears itself. */
    private void changeViews(List<com.torrenta.store.SavedView> views) {
        settings.setSavedViews(views);
        settings.saveLater();
        refreshSidebar(lastSnapshot);
        if (sidebarSelection.view().kind() == SidebarFilter.Kind.VIEW
                && views.stream()
                        .noneMatch(v -> v.slug().equals(sidebarSelection.view().value())))
            setSidebarSelection(sidebarSelection.cleared(SidebarFilter.Axis.VIEW));
        else applyFilters();
    }

    /** An entry chosen in the sidebar by hand (or a section's All, when its choice vanished). */
    private void onSidebarChoice(SidebarEntries.Entry entry) {
        setSidebarSelection(sidebarSelection.choose(entry.filter, entry.axis));
    }

    /** Chooses a filter from code: a palette command, the capture hook. */
    private void chooseFilter(SidebarFilter filter) {
        setSidebarSelection(sidebarSelection.with(filter));
    }

    /** The selection in force: the sidebar draws it, the list obeys it, the settings keep it. */
    private void setSidebarSelection(SidebarSelection selection) {
        sidebarSelection = selection;
        viewChosen.set(selection.view().kind() == SidebarFilter.Kind.VIEW);
        sidebar.select(selection);
        applyFilters();
        selection.format().forEach((axis, text) -> settings.setSidebarChoice(axis.key(), text));
        settings.saveLater();
    }

    private void onSidebarCollapse(java.util.Set<SidebarFilter.Axis> collapsed) {
        settings.setSidebarCollapsed(
                collapsed.stream().map(SidebarFilter.Axis::key).toList());
        settings.saveLater();
    }

    /** The query, sidebar choice and saved views the list was last filtered by. */
    private @Nullable List<Object> appliedFilter;

    private void applyFilters() {
        // The sidebar's choice narrows the list only where it can be seen: not in Simple mode.
        SidebarSelection chosen = SimpleMode.chrome(simpleOn.get()) ? sidebarSelection : SidebarSelection.ALL;
        String query = omnibox.query();
        List<com.torrenta.store.SavedView> views = settings.savedViews();
        // A new predicate replaces every row, and the table keeps one selected row through that:
        // typing '>' (the query unchanged) took a multiple selection down to one, so a typed
        // command reached one torrent. The same filter again is left alone.
        List<Object> applied = List.of(query, chosen, views);
        if (!applied.equals(appliedFilter)) {
            appliedFilter = applied;
            filtered.setPredicate(rowFilter(query, chosen, views));
        }
        filterSaveable.set(!query.isBlank());
    }

    /**
     * Puts the sidebar on the left of the transfers or their right; the rule beside it moves to
     * the side that faces the list. Hiding it is {@link #setSidebarVisible}, and keeps the side.
     */
    private void placeSidebar(SidebarPlace side) {
        boolean right = side == SidebarPlace.RIGHT;
        // Out of both slots first: a node in one slot cannot be put in the other.
        transfersFrame.setLeft(null);
        transfersFrame.setRight(null);
        // Out of the frame in Simple mode, rather than hidden: its visibility is the saved choice.
        if (SimpleMode.chrome(simpleOn.get())) {
            if (right) transfersFrame.setRight(sidebar);
            else transfersFrame.setLeft(sidebar);
        }
        sidebar.pseudoClassStateChanged(BESIDE, right);
        sidebar.setRight(right);
        if (sidebarRightItem != null) sidebarRightItem.setSelected(right);
    }

    /** The side the settings name, applied; and whether it shows, when Settings changed that. */
    private void applySidebarPlace() {
        placeSidebar(SidebarPlace.of(true, settings.sidebarSide()));
        if (sidebar.isVisible() != settings.sidebar()) sidebar.setVisible(settings.sidebar());
    }

    /** Left to right and back; a hidden sidebar shows, on the new side. */
    private void switchSidebarSide() {
        SidebarPlace next = SidebarPlace.of(true, settings.sidebarSide()).otherSide();
        settings.setSidebarSide(next.id());
        settings.saveLater();
        placeSidebar(next);
        if (!sidebar.isVisible()) setSidebarVisible(true);
    }

    private void setSidebarVisible(boolean visible) {
        javafx.scene.Node before = focusOwner();
        sidebar.setVisible(visible);
        if (!visible) focusBackFrom(sidebar, before);
    }

    // ---- focus back to the content (TABS-19) --------------------------------------------------

    /** The window's centre: the views, the list and the details, under the chrome (TABS-19). */
    private javafx.scene.@Nullable Node contentArea;

    /** The content's last focus owner: the list, a search field, a view's own list. Never a panel's. */
    private java.lang.ref.WeakReference<javafx.scene.Node> contentFocus = new java.lang.ref.WeakReference<>(null);

    private javafx.scene.@Nullable Node focusOwner() {
        Scene scene = stage.getScene();
        return scene == null ? null : scene.getFocusOwner();
    }

    /** Remembers the focus owner while it is in the content, outside both panels. */
    private void watchContentFocus(Scene scene) {
        scene.focusOwnerProperty().addListener((o, was, now) -> {
            javafx.scene.Node content = contentArea;
            if (now != null && content != null && within(now, content) && !within(now, sidebar) && !within(now, detail))
                contentFocus = new java.lang.ref.WeakReference<>(now);
        });
    }

    /**
     * TABS-19 (Pauta 6.2.0): a panel hidden while it held the keyboard gives it back to where it was
     * in the content, else to the view's list. A panel hidden from elsewhere leaves the focus alone.
     */
    private void focusBackFrom(javafx.scene.Node panel, javafx.scene.@Nullable Node before) {
        if (!within(before, panel)) return;
        javafx.scene.Node back = contentFocus.get();
        if (back != null && back.getScene() == stage.getScene() && showing(back) && !back.isDisabled())
            back.requestFocus();
        else focusList();
    }

    private void focusSidebar() {
        if (!sidebar.isVisible()) setSidebarVisible(true);
        sidebar.focus();
    }

    /**
     * ACC-06: the keyboard to the next region of the window, or the previous: the sidebar, the
     * view's list, the details pane, those that show, in that order, round again at the end.
     */
    private void focusRegion(int delta) {
        javafx.scene.Node owner = stage.getScene().getFocusOwner();
        boolean[] shown = {showing(sidebar), true, view == View.TRANSFERS && showing(detail)};
        int current = within(owner, sidebar) ? 0 : within(owner, detail) ? 2 : 1;
        switch (FocusRegions.step(shown, current, delta)) {
            case 0 -> sidebar.focus();
            case 2 -> detail.focus();
            default -> focusList();
        }
    }

    /** Whether {@code node} is in the scene with every ancestor showing. */
    private static boolean showing(javafx.scene.Node node) {
        if (node.getScene() == null) return false;
        for (javafx.scene.Node n = node; n != null; n = n.getParent()) if (!n.isVisible()) return false;
        return true;
    }

    private static boolean within(javafx.scene.@Nullable Node node, javafx.scene.Node region) {
        for (javafx.scene.Node n = node; n != null; n = n.getParent()) if (n == region) return true;
        return false;
    }

    /** {@link #focusRegion}, for a test that starts from a known region. */
    void focusRegionForTest(int delta) {
        focusRegion(delta);
    }

    /** Which region has the keyboard now, 0 sidebar, 1 list, 2 details: the test's (ACC-06). */
    int regionForTest() {
        javafx.scene.Node owner = stage.getScene().getFocusOwner();
        return within(owner, sidebar) ? 0 : within(owner, detail) ? 2 : 1;
    }

    /** {@code key} names the status sentence ({@code status.copied.*}), given the selection's size. */
    private void copyToClipboard(String key, Function<Torrent, String> text) {
        copyToClipboard(key, selectedTorrents(), text);
    }

    private void copyToClipboard(String key, List<Torrent> selected, Function<Torrent, String> text) {
        if (selected.isEmpty()) return;
        ClipboardContent content = new ClipboardContent();
        content.putString(String.join("\n", selected.stream().map(text).toList()));
        Clipboard.getSystemClipboard().setContent(content);
        setStatus(tr(key, selected.size()));
    }

    private void copyMagnetLinks() {
        List<Torrent> selected = torrentsSelected();
        if (selected.isEmpty() || engine == null) return;
        Engine e = engine;
        Thread.ofVirtual().name("engine-magnet").start(() -> {
            List<String> links = new ArrayList<>();
            for (Torrent t : selected) {
                try {
                    links.add(e.magnetLink(t.id()));
                } catch (EngineException ex) {
                    links.add("magnet:?xt=urn:btih:" + t.id());
                }
            }
            Platform.runLater(() -> {
                ClipboardContent content = new ClipboardContent();
                content.putString(String.join("\n", links));
                Clipboard.getSystemClipboard().setContent(content);
                say("status.copied.magnet", links.size());
            });
        });
    }

    /**
     * Torrent → Rename… (F2): the name the list, the log and run-on-event show; the files keep
     * theirs (the Files tab renames those). Empty goes back to the torrent's own name. One torrent
     * at a time, since one name for several says nothing.
     */
    private void renameTorrent() {
        List<Torrent> selected = selectedTorrents();
        if (selected.isEmpty() || engine == null || (promptDialog != null && promptDialog.isShowing())) return;
        if (selected.size() > 1) {
            say("status.rename.one");
            return;
        }
        Torrent t = selected.get(0);
        // On the next pulse: a nested event loop cannot start inside an animation or layout pass.
        Platform.runLater(() -> {
            javafx.scene.control.TextInputDialog prompt = new javafx.scene.control.TextInputDialog(t.name());
            prompt.initOwner(stage);
            DialogPanes.styled(prompt.getDialogPane());
            prompt.setTitle(tr("window.rename.title"));
            prompt.setHeaderText(tr("window.rename.header"));
            StockButtons.translate(prompt);
            prompt.getEditor().setPrefColumnCount(40);
            String typed = renameForCapture;
            renameForCapture = null;
            if (typed != null) {
                Platform.runLater(() -> {
                    prompt.getEditor().setText(typed);
                    StockButtons.okButton(prompt).fire();
                });
            }
            promptDialog = prompt;
            prompt.showAndWait()
                    .map(String::strip)
                    .filter(name -> !name.equals(t.name()))
                    .ifPresent(name -> renameTo(t, name));
        });
    }

    /** What the capture hook types into the next Rename dialog before pressing OK. */
    private @Nullable String renameForCapture;

    private void renameTo(Torrent t, String name) {
        onTorrents(
                name.isEmpty() ? tr("actions.verb.nameRestored") : tr("actions.verb.renamed", name),
                List.of(t),
                (e, x) -> e.rename(x.id(), name));
    }

    /**
     * Torrent → Export .torrent…: one torrent to a file chosen in a save dialog, several into a
     * folder under their own names, never over a file already there. The bytes come from the
     * engine on a worker and are written beside their final name, then moved into place.
     */
    private void exportTorrents() {
        List<Torrent> selected = torrentsSelected();
        if (selected.isEmpty() || engine == null) return;
        Map<Torrent, Path> targets = new LinkedHashMap<>();
        if (selected.size() == 1) {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(tr("window.export.title"));
            chooser.getExtensionFilters()
                    .add(new FileChooser.ExtensionFilter(tr("window.addFile.filter"), "*.torrent"));
            chooser.setInitialFileName(Actions.exportFileName(selected.get(0).name()));
            java.io.File file = chooser.showSaveDialog(stage);
            if (file == null) return;
            targets.put(selected.get(0), file.toPath());
        } else {
            javafx.stage.DirectoryChooser chooser = new javafx.stage.DirectoryChooser();
            chooser.setTitle(tr("window.export.folderTitle", selected.size()));
            java.io.File dir = chooser.showDialog(stage);
            if (dir == null) return;
            exportInto(selected, dir.toPath());
            return;
        }
        export(targets);
    }

    /** Into {@code dir}, its listing read on a virtual thread (PERF-01), then the export as usual. */
    private void exportInto(List<Torrent> torrents, Path dir) {
        OffFx.run("export-names", () -> {
            Map<Torrent, Path> targets = exportTargets(torrents, dir);
            OffFx.back(() -> export(targets));
        });
    }

    /** Each torrent's file in {@code dir}: its own name, made unique against what is there. */
    private static Map<Torrent, Path> exportTargets(List<Torrent> torrents, Path dir) {
        Set<String> taken = new HashSet<>();
        String[] present = dir.toFile().list();
        if (present != null) taken.addAll(List.of(present));
        Map<Torrent, Path> targets = new LinkedHashMap<>();
        for (Torrent t : torrents) {
            String name = Actions.unusedName(Actions.exportFileName(t.name()), taken);
            taken.add(name);
            targets.put(t, dir.resolve(name));
        }
        return targets;
    }

    private void export(Map<Torrent, Path> targets) {
        onTorrents(tr("actions.verb.exported"), List.copyOf(targets.keySet()), (e, t) -> {
            try {
                CreateDialog.write(Objects.requireNonNull(targets.get(t), "one of the keys"), e.exportTorrent(t.id()));
            } catch (IOException ex) {
                throw new EngineException(tr("status.export.writeFailed", targets.get(t), ex.getMessage()), ex);
            }
        });
    }

    private void openFolder() {
        List<Torrent> selected = selectedTorrents();
        if (selected.isEmpty()) return;
        String path = selected.get(0).savePath();
        if (path == null || path.isBlank()) return;
        opener.accept(Path.of(path).toUri().toString());
    }

    /** The torrent the detail pane shows, or null with no single selection or none in the list. */
    private @Nullable Torrent detailTorrent() {
        String id = detailId;
        TorrentRow row = id == null ? null : rows.get(id);
        return row == null ? null : row.torrent();
    }
    /** The Queue submenu's commands, top to bottom. */
    private static final List<String> QUEUE_COMMANDS =
            List.of("torrent.queue.top", "torrent.queue.up", "torrent.queue.down", "torrent.queue.bottom");

    /**
     * Why a command cannot run now (KBD-04), by the condition its enabled state is: the selection, a
     * file chosen, an update offered. Filled as the conditions are made; {@link #gate} carries a
     * condition's reason to the gated binding.
     */
    private final Map<javafx.beans.value.ObservableBooleanValue, String> reasonOf = new java.util.IdentityHashMap<>();

    /** The reason key of each command whose condition has one. */
    private final Map<String, String> reasonKeyById = new java.util.HashMap<>();

    /** {@code condition}, remembered with the catalogue key of the reason it is off. */
    private <T extends javafx.beans.value.ObservableBooleanValue> T because(T condition, String reasonKey) {
        reasonOf.put(condition, reasonKey);
        return condition;
    }

    /**
     * Why command {@code id} cannot run now, in the catalogue's words (KBD-04): an engine that cannot
     * do it, Simple mode, else its condition's reason, else the general one. FX thread.
     */
    String unavailableReason(String id) {
        if (!CapabilityRules.commandShown(id, capabilities)) return tr("unavailable.engine");
        if (!SimpleMode.keeps(id, simpleOn.get())) return tr("unavailable.simple");
        String key = reasonKeyById.get(id);
        if (key == null) return tr("unavailable.now");
        // What needs a particular kind of torrent asks first for any, while none is selected.
        if (SELECTION_KINDS.contains(key) && table.getSelectionModel().isEmpty()) return tr("unavailable.selection");
        return tr(key);
    }

    /** The reasons of conditions on what kind of torrent is selected, each of which needs one first. */
    private static final java.util.Set<String> SELECTION_KINDS =
            java.util.Set.of("unavailable.torrents", "unavailable.filesToChoose", "unavailable.published");

    /**
     * A key the list handles itself, named as every chord is (INTL-13): the toolkit's own text for
     * it, never a translation, so it reads as the keyboard and the other chords do.
     */
    private static String keyName(KeyCode code, KeyCombination.Modifier... modifiers) {
        return new KeyCodeCombination(code, modifiers).getDisplayText();
    }

    private List<Command> buildCommands() {
        BooleanBinding selection =
                because(Bindings.isNotEmpty(table.getSelectionModel().getSelectedItems()), "unavailable.selection");
        because(canUndo, "unavailable.undo");
        because(engineDown, "unavailable.engineUp");
        because(filterSaveable, "unavailable.filter");
        because(updateOffered, "unavailable.update");
        because(viewChosen, "unavailable.view");
        BooleanBinding always = Bindings.createBooleanBinding(() -> true);
        // What only a torrent understands is off for a selection of downloads from links alone, and
        // skips the downloads in a mixed one (torrentsSelected).
        BooleanBinding torrents = because(
                Bindings.createBooleanBinding(
                        () -> Actions.anyTorrent(selectedTorrents()),
                        table.getSelectionModel().getSelectedItems()),
                "unavailable.torrents");
        // A torrent added with "Add now, pick files when ready" until its files have been chosen;
        // the settings are not observable, so a change of mark bumps pickFilesMarks.
        BooleanBinding filesToChoose = because(
                Bindings.createBooleanBinding(
                        () -> Actions.canChooseFiles(
                                table.getSelectionModel().getSelectedItems().stream()
                                        .map(TorrentRow::id)
                                        .toList(),
                                settings::filesToPick),
                        table.getSelectionModel().getSelectedItems(),
                        pickFilesMarks),
                "unavailable.filesToChoose");
        BooleanBinding published = because(
                Bindings.createBooleanBinding(
                        () -> selectedPublication().isPresent(),
                        table.getSelectionModel().getSelectedItems(),
                        publicationMarks),
                "unavailable.published");
        List<Command> all = new ArrayList<>(List.of(
                new Command("torrent.newVersion", null, gate("torrent.newVersion", published), this::newVersion),
                new Command(
                        "torrent.copyUpdatableLink",
                        null,
                        gate("torrent.copyUpdatableLink", published),
                        this::copyUpdatableLink),
                new Command("file.create", Chords.of("file.create"), gate("file.create", always), this::createTorrent),
                new Command("file.open", Chords.of("file.open"), always, this::addTorrentFile),
                new Command("file.addMagnet", Chords.of("file.addMagnet"), always, this::addMagnetLink),
                // The chord is a scene accelerator, not a menu one: Ctrl+V in a text field must paste.
                new Command(
                        "file.addFromClipboard",
                        null,
                        Chords.of("file.addFromClipboard").getDisplayText(),
                        always,
                        this::addFromClipboard),
                new Command("torrent.pauseResume", null, keyName(KeyCode.SPACE), selection, this::togglePause),
                new Command(
                        "torrent.forceResume",
                        Chords.of("torrent.forceResume"),
                        selection,
                        () -> onSelection(tr("actions.verb.forced"), (e, t) -> e.forceResume(t.id()))),
                new Command(
                        "torrent.recheck",
                        Chords.of("torrent.recheck"),
                        torrents,
                        () -> onTorrents(
                                tr("actions.verb.rechecking"), torrentsSelected(), (e, t) -> e.recheck(t.id()))),
                new Command(
                        "torrent.reannounce",
                        Chords.of("torrent.reannounce"),
                        torrents,
                        () -> onTorrents(
                                tr("actions.verb.reannounced"), torrentsSelected(), (e, t) -> e.reannounce(t.id()))),
                new Command(
                        "torrent.sequential",
                        Chords.of("torrent.sequential"),
                        gate("torrent.sequential", torrents),
                        this::toggleSequential),
                new Command("torrent.superSeed", null, gate("torrent.superSeed", torrents), this::toggleSuperSeeding),
                new Command("torrent.limits", Chords.of("torrent.limits"), selection, this::editLimits),
                // The four chords are also taken on the table itself (onTableChord): its own
                // Ctrl+Shift+arrow bindings would consume them before the accelerators saw them.
                new Command(
                        "torrent.queue.top",
                        Chords.of("torrent.queue.top"),
                        gate("torrent.queue.top", torrents),
                        () -> queueMove(Engine.QueueMove.TOP)),
                new Command(
                        "torrent.queue.up",
                        Chords.of("torrent.queue.up"),
                        gate("torrent.queue.up", torrents),
                        () -> queueMove(Engine.QueueMove.UP)),
                new Command(
                        "torrent.queue.down",
                        Chords.of("torrent.queue.down"),
                        gate("torrent.queue.down", torrents),
                        () -> queueMove(Engine.QueueMove.DOWN)),
                new Command(
                        "torrent.queue.bottom",
                        Chords.of("torrent.queue.bottom"),
                        gate("torrent.queue.bottom", torrents),
                        () -> queueMove(Engine.QueueMove.BOTTOM)),
                new Command(
                        "torrent.setLocation",
                        Chords.of("torrent.setLocation"),
                        gate("torrent.setLocation", selection),
                        this::setLocation),
                new Command(
                        "torrent.chooseFiles",
                        null,
                        filesToChoose,
                        () -> selectedTorrents().stream().findFirst().ifPresent(t -> chooseFiles(t.id()))),
                new Command("torrent.setCategory", Chords.of("torrent.setCategory"), selection, this::chooseCategory),
                new Command("torrent.editTags", Chords.of("torrent.editTags"), selection, this::editTags),
                new Command("torrent.manageCategories", null, always, () -> {
                    settingsWindow().show(stage);
                    settingsWindow().selectPageForCapture("LABELS");
                }),
                new Command(
                        "torrent.copyName",
                        Chords.of("torrent.copyName"),
                        selection,
                        () -> copyToClipboard("status.copied.name", Torrent::name)),
                new Command(
                        "torrent.copyHash",
                        Chords.of("torrent.copyHash"),
                        torrents,
                        () -> copyToClipboard("status.copied.infoHash", torrentsSelected(), Torrent::id)),
                new Command("torrent.copyMagnet", Chords.of("torrent.copyMagnet"), torrents, this::copyMagnetLinks),
                // F2 is handled on the table, like Space and Delete: a text field takes it too.
                new Command("torrent.rename", null, "F2", gate("torrent.rename", selection), this::renameTorrent),
                new Command("edit.undo", null, Chords.of("edit.undo").getDisplayText(), canUndo, this::undoNewest),
                new Command(
                        "torrent.export",
                        Chords.of("torrent.export"),
                        gate("torrent.export", torrents),
                        this::exportTorrents),
                new Command(
                        "torrent.openFolder",
                        Chords.of("torrent.openFolder"),
                        gate("torrent.openFolder", selection),
                        this::openFolder),
                new Command("torrent.remove", null, keyName(KeyCode.DELETE), selection, () -> remove(false)),
                new Command(
                        "torrent.removeWithData",
                        null,
                        keyName(KeyCode.DELETE, KeyCombination.SHIFT_DOWN),
                        selection,
                        () -> remove(true)),
                new Command(
                        "speed.toggleAlternative",
                        Chords.of("speed.toggleAlternative"),
                        always,
                        this::toggleAlternativeSpeed),
                new Command("app.quit", Chords.of("app.quit"), always, this::quit),
                new Command("help.checkForUpdates", null, always, this::checkForUpdatesNow),
                new Command("help.about", null, always, this::showAbout),
                new Command("help.pauta", null, always, this::showPauta),
                new Command("help.documentation", null, always, () -> opener.accept(AppInfo.DOCS)),
                // The keyboard reference is the keybinding editor: Settings' Keyboard page, searchable
                // and grouped as the menus are (DOCS-08).
                new Command("help.keyboardShortcuts", null, always, () -> {
                    settingsWindow().show(stage);
                    settingsWindow().selectPage("KEYBOARD");
                }),
                new Command(
                        "app.settings",
                        Chords.of("app.settings"),
                        always,
                        () -> settingsWindow().show(stage)),
                new Command("engine.switchProfile", null, always, this::chooseProfile),
                new Command(
                        "file.importFromClient", null, gate("file.importFromClient", always), this::importFromClient),
                new Command("app.exportConfiguration", null, always, this::exportConfiguration),
                new Command("app.importConfiguration", null, always, this::importConfiguration),
                // SET-19: a sync round on demand, besides the rounds at start and after a change.
                new Command("app.syncNow", null, always, () -> sync.syncNow()),
                new Command("engine.retry", null, engineDown, () -> startEngine(profile)),
                new Command("view.search", Chords.of("view.search"), always, this::showSearch),
                new Command(
                        "search.clear",
                        null,
                        tr("dialog.common.key.esc"),
                        searchPane.clearableProperty(),
                        this::clearSearch),
                new Command("view.rss", Chords.of("view.rss"), always, this::showRss),
                new Command("rss.runRules", null, always, rss::runRulesNow),
                new Command("view.transfers", null, tr("dialog.common.key.esc"), always, this::showTransfers),
                // The cycling chords are a scene filter, not accelerators: Ctrl+Tab is focus
                // traversal's key, and an accelerator would lose it to the focused control.
                new Command(
                        "view.next",
                        null,
                        Chords.of("view.next").getDisplayText(),
                        always,
                        () -> show(ViewSwitch.next(view))),
                new Command(
                        "view.previous",
                        null,
                        Chords.of("view.previous").getDisplayText(),
                        always,
                        () -> show(ViewSwitch.previous(view))),
                new Command(
                        "filter.focus", null, Chords.of("filter.focus").getDisplayText(), always, this::focusFilter),
                new Command("filter.saveView", Chords.of("filter.saveView"), filterSaveable, this::saveView),
                new Command("view.toggleDensity", null, always, () -> chooseDensity(density.other())),
                new Command(
                        "edit.selectAll",
                        null,
                        Chords.of("edit.selectAll").getDisplayText(),
                        always,
                        () -> table.getSelectionModel().selectAll()),
                // Its chord is the scene's (palette.show in sceneActions), like the logs' below.
                new Command(
                        "palette.show",
                        null,
                        Chords.of("palette.show").getDisplayText(),
                        always,
                        () -> palette.show(offeredCommands())),
                new Command(
                        "view.eventLog",
                        null,
                        Chords.of("view.eventLog").getDisplayText(),
                        always,
                        () -> logWindow().show()),
                new Command(
                        "view.statistics",
                        null,
                        Chords.of("view.statistics").getDisplayText(),
                        always,
                        () -> statsWindow().show()),
                new Command(
                        "view.messageLog",
                        null,
                        Chords.of("view.messageLog").getDisplayText(),
                        always,
                        () -> messagePopup.toggle()),
                new Command("view.debugLog", null, always, this::showDebugLog),
                new Command("help.reportProblem", null, always, this::showReportProblem),
                new Command("view.toggleToolbar", null, always, () -> toolbar.setVisible(!toolbar.isVisible())),
                new Command("view.toggleStatusBar", null, always, () -> statusBar.setVisible(!statusBar.isVisible())),
                new Command(
                        "tool.sidebar",
                        Chords.of("tool.sidebar"),
                        always,
                        () -> setSidebarVisible(!sidebar.isVisible())),
                new Command("view.focusSidebar", Chords.of("view.focusSidebar"), always, this::focusSidebar),
                new Command("view.focusNextRegion", Chords.of("view.focusNextRegion"), always, () -> focusRegion(1)),
                new Command(
                        "view.focusPreviousRegion",
                        Chords.of("view.focusPreviousRegion"),
                        always,
                        () -> focusRegion(-1)),
                new Command("view.sidebarSide", null, always, this::switchSidebarSide),
                new Command("tool.detail", Chords.of("tool.detail"), always, this::toggleDetail),
                new Command("view.detailSide", null, always, this::switchDetailSide),
                new Command("view.toggleSimple", null, always, this::toggleSimple),
                new Command(
                        "view.zoomIn", Chords.of("view.zoomIn"), always, () -> zoomTo(UiZoom.in(settings.uiZoom()))),
                new Command(
                        "view.zoomOut", Chords.of("view.zoomOut"), always, () -> zoomTo(UiZoom.out(settings.uiZoom()))),
                new Command(
                        "view.zoomReset",
                        Chords.of("view.zoomReset"),
                        always,
                        () -> zoomTo(com.torrenta.store.Settings.DEFAULT_UI_ZOOM))));
        // One per density, the View menu's radio rows.
        for (Density d : Density.values()) {
            all.add(new Command("view.density." + d.id(), null, always, () -> chooseDensity(d)));
        }
        // One "Show: …" per status, and Show: All, so a filter is picked without the mouse.
        all.add(new Command("filter.show.all", null, always, () -> chooseFilter(SidebarFilter.ALL)));
        for (SidebarStatus status : SidebarStatus.values()) {
            all.add(new Command(
                    "filter.show." + status.key(), null, always, () -> chooseFilter(SidebarFilter.status(status))));
        }
        all.addAll(menuCommands(always));
        all.addAll(settingsTableCommands(always));
        // One per setting row (SET-06): Settings opened on it, its box flipped or its field focused.
        for (var row : SettingsRows.ROWS)
            all.add(in(row.getKey(), always, () -> {
                openSettingsPage(row.getValue().name());
                settingsWindow().revealRow(row.getKey(), row.getValue());
            }));
        for (Command c : all) {
            String key = reasonOf.get(c.enabled());
            if (key != null) reasonKeyById.put(c.id(), key);
        }
        return all.stream().map(this::simpleGate).toList();
    }

    /**
     * What the right-click menus, the log windows' buttons and the Help menu's update rows do, each a
     * command of its own (KBD-01, MENU-05): the menus and buttons call what these call, so the palette
     * and a key reach every one. Titled from the catalogue as "Area: Row" where the row's words need their place.
     */
    private List<Command> menuCommands(BooleanBinding always) {
        BooleanBinding file = because(detail.fileChosen(), "unavailable.file");
        BooleanBinding peer = because(detail.peerChosen(), "unavailable.peer");
        BooleanBinding result = because(searchPane.resultChosen(), "unavailable.result");
        BooleanBinding article = because(rssPane.articleChosen(), "unavailable.article");
        BooleanBinding feed = because(rssPane.feedChosen(), "unavailable.feed");
        return List.of(
                in("files.open", file, detail::openSelectedFile),
                in("files.openFolder", file, detail::openSelectedFolder),
                in("files.rename", file, detail::renameSelectedFile),
                in("files.stream", file, detail::streamSelectedFile),
                in("files.copyStreamUrl", file, detail::copySelectedStreamUrl),
                in("peers.ban", peer, () -> detail.banPeer(detail.selectedPeerAddress())),
                in("peers.copyAddress", peer, () -> detail.copyPeerAddress(detail.selectedPeerAddress())),
                in("search.addResult", result, searchPane::addSelected),
                in("search.copyLink", result, searchPane::copySelectedLink),
                in("search.openDetail", result, searchPane::openSelectedDetail),
                in("search.onlyProvider", result, searchPane::onlySelectedProvider),
                in("search.hideProvider", result, searchPane::hideSelectedProvider),
                in("search.onlyCategory", result, searchPane::onlySelectedCategory),
                in("rss.addArticle", article, rssPane::addSelectedArticle),
                in("rss.downloadArticle", article, rssPane::downloadSelectedArticle),
                in("rss.openLink", article, rssPane::openSelectedLink),
                in("rss.copyLink", article, rssPane::copySelectedLink),
                in("rss.createRule", article, rssPane::ruleFromSelected),
                in("rss.toggleRead", article, rssPane::toggleRead),
                in("rss.markFeedRead", always, rssPane::markFeedRead),
                in("rss.refreshFeed", always, rssPane::refreshSelected),
                in("rss.editFeed", feed, rssPane::editFeed),
                in("rss.removeFeed", feed, rssPane::removeFeed),
                in("rss.addFeed", always, () -> rssPane.addFeed("")),
                in("filter.renameView", viewChosen, () -> chosenView().ifPresent(viewActions::rename)),
                in(
                        "filter.requeryView",
                        viewChosen.and(filterSaveable),
                        () -> chosenView().ifPresent(viewActions::useCurrentFilter)),
                in("filter.deleteView", viewChosen, () -> chosenView().ifPresent(viewActions::delete)),
                in("debugLog.find", always, () -> {
                    showDebugLog();
                    debugLogWindow().findBar().openOrNext();
                }),
                in("debugLog.copy", always, () -> debugLogWindow().copyAll()),
                in("debugLog.copySelection", always, () -> debugLogWindow().copySelection()),
                in("debugLog.export", always, () -> {
                    showDebugLog();
                    debugLogWindow().export();
                }),
                in("debugLog.clear", always, () -> debugLogWindow().clearLog()),
                in("messageLog.copy", always, () -> messagePopup.copyLines()),
                in("messageLog.clear", always, () -> messagePopup.clearLog()),
                in("eventLog.copy", always, () -> logWindow().copyVisible()),
                in("eventLog.clear", always, () -> logWindow().clearLog()),
                new Command("help.downloadUpdate", null, updateOffered, this::downloadUpdate),
                new Command("help.skipUpdate", null, updateOffered, this::skipUpdate),
                in("trackers.add", always, detail::addTrackers),
                in("trackers.remove", detail.trackerChosen(), detail::removeSelectedTracker),
                in("trackers.copyUrl", detail.trackerChosen(), detail::copySelectedTrackerUrl),
                in("webSeeds.add", always, detail::addWebSeeds),
                in("webSeeds.remove", detail.webSeedChosen(), detail::removeSelectedWebSeed),
                in("webSeeds.copyUrl", detail.webSeedChosen(), detail::copySelectedWebSeed),
                in("detailLog.copy", always, detail::copyLogLines),
                in("addDialog.priority.high", always, () -> prioritizeInAddDialog(com.torrenta.engine.Priority.HIGH)),
                in(
                        "addDialog.priority.normal",
                        always,
                        () -> prioritizeInAddDialog(com.torrenta.engine.Priority.NORMAL)),
                in("addDialog.priority.low", always, () -> prioritizeInAddDialog(com.torrenta.engine.Priority.LOW)),
                in("addDialog.priority.skip", always, () -> prioritizeInAddDialog(com.torrenta.engine.Priority.IGNORE)),
                in("tags.onAll", always, () -> tickInTagsDialog(true)),
                in("tags.offAll", always, () -> tickInTagsDialog(false)),
                in("import.tick", always, () -> tickInImportDialog(true)),
                in("import.untick", always, () -> tickInImportDialog(false)),
                in("rule.copyMatch", always, () -> inRuleDialog(RuleDialog::copySelectedMatch)),
                in("rule.allFeeds", always, () -> inRuleDialog(d -> d.tickAllFeeds(true))),
                in("rule.noFeeds", always, () -> inRuleDialog(d -> d.tickAllFeeds(false))));
    }

    /** One command per Settings table action (KBD-01, MENU-05): its page opened, then the action run. */
    private List<Command> settingsTableCommands(BooleanBinding always) {
        List<Command> out = new ArrayList<>();
        SettingsWindow.TABLE_ACTIONS.forEach((id, page) -> out.add(in(id, always, () -> {
            openSettingsPage(page.name());
            settingsWindow().runTableAction(id);
        })));
        return out;
    }

    private void prioritizeInAddDialog(com.torrenta.engine.Priority p) {
        AddDialog d = currentDialog;
        if (d != null && d.isShowing()) d.prioritizeSelected(p);
    }

    private void tickInTagsDialog(boolean on) {
        TagsDialog d = tagsDialog;
        if (d != null) d.tickSelected(on);
    }

    private void tickInImportDialog(boolean on) {
        ImportDialog d = importDialog;
        if (d != null) d.tickSelected(on);
    }

    private void inRuleDialog(Consumer<RuleDialog> then) {
        ifSettingsBuilt(sw -> {
            RuleDialog d = sw.openRuleDialog();
            if (d != null) then.accept(d);
        });
    }

    /** The interface zoom at {@code percent} (WIN-12): every window at once, kept for the next start. */
    private void zoomTo(int percent) {
        settings.setUiZoom(percent);
        settings.saveLater();
        // The sheets scaled off the FX thread, then swapped in, unless another zoom came first.
        UiZoom.applySoon(percent, p -> p == settings.uiZoom());
        ifSettingsBuilt(SettingsWindow::reloadFromSettings);
        say("status.zoom", settings.uiZoom());
    }

    /** A menu's command: titled from the catalogue ("Peers: Ban Peer"), with no chord until one is given. */
    private static Command in(String id, javafx.beans.value.ObservableBooleanValue enabled, Runnable run) {
        return new Command(id, null, enabled, run);
    }

    /** The saved view chosen in the sidebar, if one is. */
    private java.util.Optional<String> chosenView() {
        SidebarFilter view = sidebarSelection.view();
        return view.kind() == SidebarFilter.Kind.VIEW
                ? java.util.Optional.of(view.value())
                : java.util.Optional.empty();
    }

    /** A command Simple mode leaves out, dead while the mode is on; a kept one as it is. */
    private Command simpleGate(Command c) {
        if (SimpleMode.COMMANDS.contains(c.id())) return c;
        return new Command(c.id(), c.accelerator(), c.hint(), Bindings.and(c.enabled(), simpleOn.not()), c.run());
    }

    /** Whether a scene chord's action may run: anything but a command Simple mode leaves out. */
    private boolean simpleAllows(String id) {
        return SimpleMode.keeps(id, simpleOn.get()) || baseCommands.stream().noneMatch(c -> c.id().equals(id));
    }

    /** Every row of the menu bar as "Menu > Row", submenus' rows under theirs, separators left out: the test's. */
    List<String> menuRowsForTest() {
        List<String> rows = new ArrayList<>();
        for (Menu menu : menuBar.getMenus()) addRows(rows, menu.getText(), menu.getItems());
        return rows;
    }

    private static void addRows(List<String> rows, String path, List<MenuItem> items) {
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem) continue;
            String here = path + " > " + MenuRow.titleOf(item);
            rows.add(here);
            if (item instanceof Menu sub) addRows(rows, here, sub.getItems());
        }
    }

    /** The menu bar's menus: the test's (MENU-02). */
    List<Menu> menuBarMenus() {
        return menuBar.getMenus();
    }

    /** Command {@code id}'s first row in the menu bar: the test's (MENU-02, MENU-15). */
    MenuRow barRowForTest(String id) {
        return barRows.getOrDefault(id, List.of()).getFirst();
    }

    /** Command {@code id}'s first right-click row: the test's (MENU-15). */
    MenuItem contextRowForTest(String id) {
        return commandItems.getOrDefault(id, List.of()).stream()
                .filter(item -> MenuRow.of(item) == null)
                .findFirst()
                .orElseThrow();
    }

    /**
     * The menu bar's rows that are not a command's row with its title, as "Menu > Row": the test's
     * (MENU-01). A submenu is a group, not a row; its rows are looked at.
     */
    List<String> menuBarRowsNotCommands() {
        Map<MenuItem, String> idOf = new java.util.IdentityHashMap<>();
        commandItems.forEach((id, items) -> items.forEach(item -> idOf.put(item, id)));
        List<String> out = new ArrayList<>();
        java.util.ArrayDeque<Map.Entry<String, MenuItem>> todo = new java.util.ArrayDeque<>();
        for (Menu menu : menuBar.getMenus())
            for (MenuItem item : menu.getItems()) todo.add(Map.entry(menu.getText(), item));
        while (!todo.isEmpty()) {
            var next = todo.pop();
            MenuItem item = next.getValue();
            String path = next.getKey() + " > " + MenuRow.titleOf(item);
            if (item instanceof SeparatorMenuItem) continue;
            if (item instanceof Menu sub) {
                for (MenuItem child : sub.getItems()) todo.add(Map.entry(path, child));
                continue;
            }
            String id = idOf.get(item);
            if (id == null || !command(id).label().equals(MenuRow.titleOf(item))) out.add(path);
        }
        return out;
    }

    /** The engine profile the settings name, from the store read before the window (PERF-01). */
    public com.torrenta.engine.EngineProfile chosenProfile() {
        return profiles.byId(settings.engineProfile()).orElse(com.torrenta.engine.EngineProfile.LOCAL);
    }

    /** Whether the status bar shows: the test's (WIN-01). */
    boolean statusBarShowing() {
        return statusBar.isVisible();
    }

    /** The status bar's entries, left to right, by their own (last) style class: the test's (WIN-01). */
    List<String> statusBarOrder() {
        return statusBar.getChildren().stream()
                .map(n -> n.getStyleClass().isEmpty()
                        ? n.getClass().getSimpleName()
                        : n.getStyleClass().getLast())
                .toList();
    }

    /** The commands the toolbar's buttons run, the palette's among them: the test's (TBAR-08). */
    java.util.Set<String> toolbarCommandIds() {
        java.util.Set<String> ids = new java.util.TreeSet<>(commandButtons.keySet());
        ids.add("palette.show");
        return ids;
    }

    /** The commands some row of the menu bar runs: the test's (TBAR-08). */
    java.util.Set<String> menuBarCommandIds() {
        java.util.Set<MenuItem> inBar = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<MenuItem> todo = new java.util.ArrayDeque<>();
        for (Menu menu : menuBar.getMenus()) todo.addAll(menu.getItems());
        while (!todo.isEmpty()) {
            MenuItem item = todo.pop();
            inBar.add(item);
            if (item instanceof Menu sub) todo.addAll(sub.getItems());
        }
        java.util.Set<String> ids = new java.util.TreeSet<>();
        commandItems.forEach((id, items) -> {
            if (items.stream().anyMatch(inBar::contains)) ids.add(id);
        });
        return ids;
    }

    /** The palette's line under the list, while it shows: the test's (PAL-02). */
    String paletteDescription() {
        return palette.descriptionLine();
    }

    /** Whether the palette lists {@code id}, enabled or grayed: the test's (PAL-02). */
    boolean paletteLists(String id) {
        return palette.listsForTest(id);
    }

    /** Every registered command's id, in the registry's order: the test's. */
    List<String> commandIds() {
        return commands.stream().map(Command::id).toList();
    }

    /**
     * The palette's commands: the whole registry (PAL-02). One this engine cannot run, or Simple mode
     * puts away, is disabled by its gate and listed grayed, its line saying it is not available now.
     */
    private List<Command> offeredCommands() {
        return commands;
    }

    /**
     * The icon toolbar: the common actions, each a command the menus and the palette already have,
     * with Editora's glyphs. Hidden and unmanaged together, so View → Toolbar gives the row back to
     * the list; the choice is kept.
     */
    @Initializer // from the constructor
    private HBox buildToolbar() {
        // The palette's command, as every button here runs one (TBAR-08): the menu and the chord run it too.
        paletteButton = Icons.toolbarButton(
                Icons.palette(),
                paletteButtonName(),
                () -> command("palette.show").run().run());
        // Settings alone at the right end, as Editora keeps it, Simple mode's switch beside it in
        // either mode, so the way back is one click. Search and RSS have no buttons: the view strip
        // right under the toolbar already switches to them.
        simpleButton = toolButton("view.toggleSimple");
        // The icon cluster overflows into the ToolBar's chevron as the window narrows; the tail,
        // Simple mode's switch and Settings, is a bar of its own beside it, so the overflow can
        // never take them (TBAR-15). Hidden and shown as one, under View → Toolbar.
        toolbar = new ToolBar(
                toolButton("file.create"),
                toolButton("file.open"),
                toolButton("file.addMagnet"),
                new Separator(javafx.geometry.Orientation.VERTICAL),
                toolButton("torrent.pauseResume"),
                toolButton("torrent.forceResume"),
                toolButton("torrent.recheck"),
                toolButton("torrent.remove"),
                new Separator(javafx.geometry.Orientation.VERTICAL),
                toolButton("filter.focus"),
                toolButton("view.eventLog"),
                paletteButton);
        toolbar.getStyleClass().addAll("main-toolbar", "toolbar-cluster");
        HBox.setHgrow(toolbar, Priority.ALWAYS);
        toolbar.setMinWidth(0);
        toolbarTail = new ToolBar(simpleButton, toolButton("app.settings"));
        toolbarTail.getStyleClass().addAll("main-toolbar", "toolbar-tail");
        toolbarTail.setMinWidth(Region.USE_PREF_SIZE);
        HBox band = new HBox(toolbar, toolbarTail);
        band.getStyleClass().add("main-toolbar-band");
        toolbar.setVisible(settings.toolbar());
        band.visibleProperty().bind(toolbar.visibleProperty());
        band.managedProperty().bind(toolbar.visibleProperty());
        toolbar.visibleProperty().addListener((o, was, now) -> {
            settings.setToolbar(now);
            settings.saveLater();
        });
        return band;
    }

    /** The toolbar's pinned tail, beside the icon cluster's bar (TBAR-15). */
    private ToolBar toolbarTail;

    /** The cluster's bar and the tail's: the test's (TBAR-15). */
    List<ToolBar> toolbarsForTest() {
        return List.of(toolbar, toolbarTail);
    }

    /** A toolbar button for a command: its label and chord as the name, its enabled state followed. */
    /**
     * A toolbar button for command {@code id}, its glyph the one {@link Icons#forCommand} gives the
     * command in the menus too (ICON-20): one lookup, so the two cannot drift apart.
     */
    private Button toolButton(String id) {
        Icons.Glyph icon = Icons.forCommand(id);
        if (icon == null) throw new IllegalStateException("no glyph for the toolbar's " + id);
        Command c = command(id);
        Button b = Icons.toolbarButton(icon, toolName(c), c.run());
        b.disableProperty().bind(Bindings.not(c.enabled()));
        commandButtons.put(id, b);
        return b;
    }

    /** A toolbar button's name: the command's label and, when it has one, its chord. */
    private static String toolName(Command c) {
        String name = c.label().replace("…", "");
        return c.hint().isEmpty() ? name : tr("toolbar.withChord", name, c.hint());
    }

    private Command command(String id) {
        return commands.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    /**
     * A menu item for a command, with the command's glyph beside it (see {@link Icons#forCommand}),
     * remembered so a missing capability can hide every copy of it.
     */
    /** An on/off row of the menu bar for a toggle command; the caller keeps its check. */
    private MenuRow checkItem(String id) {
        return barRow(id, MenuRow.toggle(menuIcon(Icons.forCommand(id)), systemMenu));
    }

    /**
     * A row of the menu bar for command {@code id} (MENU-02): its glyph, title and gate, with no
     * accelerator; {@link #applyKeybindings} writes its chord in, and the scene fires it.
     */
    private MenuItem barItem(String id) {
        return barRow(id, MenuRow.of(menuIcon(Icons.forCommand(id)), systemMenu))
                .item();
    }

    private MenuRow barRow(String id, MenuRow row) {
        Command c = command(id);
        row.setTitle(c.label());
        row.setChord(c.hint());
        MenuItem item = row.item();
        if (systemMenu || !(item instanceof javafx.scene.control.CustomMenuItem custom)) {
            item.disableProperty().bind(Bindings.not(c.enabled()));
            item.setOnAction(e -> command(id).run().run());
        } else {
            // KBD-04: a row that cannot run stays, grayed, with the reason as its tooltip; pressed, it
            // says why in the status bar rather than doing nothing.
            Runnable show = () -> MenuRow.showAvailability(custom, c.enabled().get() ? null : unavailableReason(id));
            c.enabled().addListener((o, was, now) -> show.run());
            show.run();
            item.setOnAction(e -> {
                if (command(id).enabled().get()) command(id).run().run();
                else say("status.unavailable", command(id).label(), unavailableReason(id));
            });
        }
        if (MenuRow.destructive(id)) item.getStyleClass().add(MenuRow.DANGER);
        commandItems.computeIfAbsent(id, k -> new ArrayList<>()).add(item);
        barRows.computeIfAbsent(id, k -> new ArrayList<>()).add(row);
        return row;
    }

    /**
     * A right-click menu's row for a command: its glyph and its chord shown as the accelerator's
     * text, a hint that never fires (MENU-15); the chord itself is the scene's.
     */
    private MenuItem menuItem(String id) {
        MenuItem item = ContextMenus.tag(command(id).menuItem(), id);
        item.setGraphic(menuIcon(Icons.forCommand(id)));
        commandItems.computeIfAbsent(id, k -> new ArrayList<>()).add(item);
        return item;
    }

    /** The menu bar's first row for command {@code id}: the test's. */
    MenuItem barItemForTest(String id) {
        return java.util.Objects.requireNonNull(barRows.get(id), id).getFirst().item();
    }

    /** The menu bar's rows by command id: their chords are written in on a keymap change. */
    private final Map<String, List<MenuRow>> barRows = new java.util.HashMap<>();

    /** Whether the menus are the macOS system menu bar's, which draws text alone (MENU-02). */
    private final boolean systemMenu = com.torrenta.Os.isMac();

    /** A glyph at the menus' size, or null for none. */
    private static javafx.scene.@Nullable Node menuIcon(Icons.@Nullable Glyph glyph) {
        return glyph == null ? null : glyph.at(Icons.MENU_SIZE);
    }

    /**
     * A command's enabled state behind its capability, when it needs one: off for an engine that
     * lacks it, so the menu item, the toolbar button, the chord and the palette entry are all dead.
     */
    private ObservableBooleanValue gate(String id, ObservableBooleanValue enabled) {
        ObservableBooleanValue gated = CapabilityRules.forCommand(id)
                .<ObservableBooleanValue>map(c -> Bindings.and(enabled, capabilityOn.get(c)))
                .orElse(enabled);
        String reason = reasonOf.get(enabled);
        if (reason != null) reasonOf.put(gated, reason);
        return gated;
    }

    /**
     * FX thread. Hides what the engine cannot do: commands (menus, toolbar, chords, palette), the
     * dialogs' choices, the Settings rows and pages. Hidden, never greyed, never imitated.
     */
    private void applyCapabilities(Engine.Capabilities caps) {
        capabilities = caps;
        capabilityOn.forEach((c, on) -> on.set(caps.has(c)));
        applyCommandVisibility();
        detail.applyCapabilities(caps);
        ifSettingsBuilt(sw -> sw.applyCapabilities(caps));
        if (welcome != null) showDownloadFolder(welcome);
    }

    /**
     * FX thread. Every menu item and toolbar button shown when the engine can run its command and
     * Simple mode keeps it; the separators then tidied, so an emptied group leaves no pair behind.
     */
    private void applyCommandVisibility() {
        boolean simple = simpleOn.get();
        commandItems.forEach((id, items) -> {
            boolean shown = CapabilityRules.commandShown(id, capabilities) && SimpleMode.keeps(id, simple);
            for (MenuItem item : items) item.setVisible(shown);
        });
        commandButtons.forEach((id, button) -> {
            boolean shown = CapabilityRules.commandShown(id, capabilities) && SimpleMode.onToolbar(id, simple);
            button.setVisible(shown);
            button.setManaged(shown);
        });
        // Every change of a button's visibility ends in one pass over the bar's separators (TBAR-05).
        MenuSeparators.tidyBar(toolbar.getItems());
        for (MenuItem item : fullOnlyItems) item.setVisible(SimpleMode.chrome(simple));
        for (Menu menu : menuBar.getMenus()) MenuSeparators.tidy(menu.getItems());
        for (ContextMenu menu : torrentMenus) MenuSeparators.tidy(menu.getItems());
    }

    /**
     * FX thread. Simple mode as the saved switch and {@code --simple} say: the commands, the
     * sidebar and its filter, the view strip, the status bar's port and DHT, the detail pane's
     * tabs. It hides and never saves, so turning it off puts each back as the settings have it.
     */
    /** The mode the menus and the window were last laid out for; null before the first pass (MENU-04). */
    private @Nullable Boolean simpleApplied;

    /** How many times the menus were laid out for a mode: the test's. */
    private int simplePasses;

    int simplePassesForTest() {
        return simplePasses;
    }

    /**
     * Lays the menus, the toolbar and the window out for Simple mode or not (MENU-04, Pauta 6.2.0):
     * only when the mode differs from the one last applied, so an Appearance change that leaves it
     * alone does not rebuild the menus.
     */
    private void applySimple() {
        boolean simple = SimpleMode.active(settings.simple(), simpleForSession);
        if (java.util.Objects.equals(simpleApplied, simple)) return;
        simpleApplied = simple;
        simplePasses++;
        simpleOn.set(simple);
        applyCommandVisibility();
        applyRows();
        boolean chrome = SimpleMode.chrome(simple);
        placeSidebar(SidebarPlace.of(true, settings.sidebarSide()));
        reveal(viewStrip, chrome);
        if (!SimpleMode.viewShown(view, simple)) show(View.TRANSFERS);
        // The poll shows them again within a second of the mode's end.
        if (!chrome) {
            reveal(portStatus, false);
            reveal(dhtStatus, false);
        }
        detail.setSimple(simple);
        applyFilters();
        if (simpleItem != null) simpleItem.setSelected(simple);
        if (simpleButton != null) simpleButton.pseudoClassStateChanged(ON, simple);
    }

    /** {@code --simple}: the mode for this session, the saved switch left as it is. */
    public void useSimpleForSession() {
        simpleForSession = true;
        applySimple();
    }

    /** View → Simple Mode, the toolbar's button, the palette: the opposite of what shows, saved. */
    private void toggleSimple() {
        boolean next = SimpleMode.toggled(simpleOn.get());
        simpleForSession = false;
        settings.setSimple(next);
        settings.saveLater();
        applySimple();
        if (settingsShowing()) settingsWindow().reloadFromSettings();
        say(next ? "status.simple.on" : "status.simple.off");
    }

    /** Simple mode, one line for the capture hook: in force, why, and what it left. */
    private String simpleForCapture() {
        List<String> buttons = commandButtons.entrySet().stream()
                .filter(e -> e.getValue().isVisible())
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        return simpleOn.get() + " saved=" + settings.simple() + " session=" + simpleForSession
                + " sidebar=" + (transfersFrame.getLeft() != null || transfersFrame.getRight() != null)
                + " strip=" + viewStrip.isVisible() + " detail-tabs=" + String.join(",", detail.shownTabs())
                + " toolbar=" + String.join(",", buttons) + " palette="
                + offeredCommands().size();
    }

    /** The capabilities the engine lacks, one line, for the capture hook; empty for libtorrent. */
    public String capabilitiesLine() {
        return CapabilityRules.missingLine(capabilities);
    }

    /** The profile in use, without its password; for the capture hook. */
    public String profileDescription() {
        return profile.toString();
    }

    /**
     * The queue chords, taken before the table's own behaviour sees them: TableView binds
     * Ctrl+Shift+Up/Down/Home/End to discontinuous selection and consumes them, so the menu
     * accelerators would never fire while the list has the focus, which is nearly always.
     */
    private void onTableChord(KeyEvent e) {
        for (String id : QUEUE_COMMANDS) {
            Command c = command(id);
            if (c.accelerator() != null && c.accelerator().match(e)) {
                if (c.enabled().get()) c.run().run();
                e.consume();
                return;
            }
        }
    }

    /** Space and Delete: on the table only, never as scene accelerators a text field could fire. */
    private void onTableKey(KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE) {
            if (escapeOnList()) e.consume();
        } else if (e.getCode() == KeyCode.SPACE) {
            command("torrent.pauseResume").run().run();
            e.consume();
        } else if (e.getCode() == KeyCode.F2 && !e.isShortcutDown() && !e.isAltDown()) {
            // Behind its capability, unlike Space: a daemon has no name of its own to give.
            Command rename = command("torrent.rename");
            if (rename.enabled().get()) rename.run().run();
            e.consume();
        } else if (e.getCode() == KeyCode.DELETE || e.getCode() == KeyCode.BACK_SPACE) {
            command(e.isShiftDown() ? "torrent.removeWithData" : "torrent.remove")
                    .run()
                    .run();
            e.consume();
        }
    }

    @Initializer // from the constructor
    private MenuBar buildMenuBar() {
        MenuItem addTorrent = barItem("file.open");
        MenuItem addMagnet = barItem("file.addMagnet");
        MenuItem addClipboard = barItem("file.addFromClipboard");

        MenuItem quit = barItem("app.quit");

        Menu file = new Menu(tr("menu.file"));
        file.getItems()
                .addAll(
                        barItem("file.create"),
                        new SeparatorMenuItem(),
                        addTorrent,
                        addMagnet,
                        addClipboard,
                        new SeparatorMenuItem(),
                        barItem("file.importFromClient"),
                        new SeparatorMenuItem(),
                        barItem("app.exportConfiguration"),
                        barItem("app.importConfiguration"),
                        barItem("app.syncNow"),
                        new SeparatorMenuItem(),
                        barItem("rss.runRules"),
                        barItem("app.settings"),
                        barItem("engine.switchProfile"),
                        new SeparatorMenuItem(),
                        quit);

        Menu torrent = new Menu(tr("menu.torrent"));
        torrent.getItems().addAll(barItem("edit.undo"), new SeparatorMenuItem());
        torrent.getItems().addAll(torrentItems(true));

        // Every row is a command's (MENU-01): its title, its chord and its gate; a check or a radio row
        // shows the state the window keeps, which the command changes.
        paletteItem = barItem("palette.show");
        MenuRow toolbarItem = checkItem("view.toggleToolbar");
        toolbarItem.setSelected(toolbar.isVisible());
        toolbar.visibleProperty().addListener((o, was, now) -> toolbarItem.setSelected(now));
        MenuRow statusBarItem = checkItem("view.toggleStatusBar");
        statusBarItem.setSelected(statusBar.isVisible());
        statusBar.visibleProperty().addListener((o, was, now) -> statusBarItem.setSelected(now));
        MenuRow sidebarItem = checkItem("tool.sidebar");
        sidebarItem.setSelected(sidebar.isVisible());
        sidebar.visibleProperty().addListener((o, was, now) -> sidebarItem.setSelected(now));
        sidebarRightItem = checkItem("view.sidebarSide");
        sidebarRightItem.setSelected(SidebarPlace.of(true, settings.sidebarSide()) == SidebarPlace.RIGHT);
        detailItem = checkItem("tool.detail");
        detailItem.setSelected(detailPlace.shown());
        // Checked while the alternative limits are in force, by hand or by the schedule; the
        // command flips the manual switch, as a click on the status bar's toggle does.
        altSpeedItem = checkItem("speed.toggleAlternative");
        altSpeedItem.setSelected(altSpeedOn);
        detailBottomItem = checkItem("view.detailSide");
        detailBottomItem.setSelected(
                !DetailPlace.of(true, settings.detailSide()).beside());
        // Checked while the mode is on, by the switch or by --simple; in both modes' View menu,
        // so whoever entered it from here finds the way out here.
        simpleItem = checkItem("view.toggleSimple");
        simpleItem.setSelected(simpleOn.get());
        fullOnlyItems.addAll(List.of(sidebarItem.item(), sidebarRightItem.item(), detailBottomItem.item()));
        for (Density d : Density.values()) {
            // A choice of two: the chosen one carries the mark, as a radio row would.
            MenuRow row = checkItem("view.density." + d.id());
            row.setSelected(d == density);
            densityItems.put(d, row);
            fullOnlyItems.add(row.item());
        }
        Menu view = new Menu(tr("menu.view"));
        view.getItems()
                .addAll(
                        barItem("view.transfers"),
                        barItem("view.search"),
                        barItem("view.rss"),
                        barItem("view.next"),
                        barItem("view.previous"),
                        new SeparatorMenuItem(),
                        toolbarItem.item(),
                        statusBarItem.item(),
                        sidebarItem.item(),
                        sidebarRightItem.item(),
                        detailItem.item(),
                        detailBottomItem.item(),
                        simpleItem.item(),
                        new SeparatorMenuItem(),
                        java.util.Objects.requireNonNull(densityItems.get(Density.COMFORTABLE))
                                .item(),
                        java.util.Objects.requireNonNull(densityItems.get(Density.COMPACT))
                                .item(),
                        new SeparatorMenuItem(),
                        barItem("view.zoomIn"),
                        barItem("view.zoomOut"),
                        barItem("view.zoomReset"),
                        new SeparatorMenuItem(),
                        altSpeedItem.item(),
                        new SeparatorMenuItem(),
                        barItem("filter.focus"),
                        barItem("filter.saveView"),
                        barItem("view.focusSidebar"),
                        barItem("view.focusNextRegion"),
                        barItem("view.focusPreviousRegion"),
                        barItem("edit.selectAll"),
                        barItem("view.eventLog"),
                        barItem("view.statistics"));

        // The two update items exist from the start and show only once a release is known, so the
        // menu's shape does not change under a hand that has learned it; the version is the status
        // bar's badge.
        downloadUpdateItem = barItem("help.downloadUpdate");
        downloadUpdateItem.setVisible(false);
        skipUpdateItem = barItem("help.skipUpdate");
        skipUpdateItem.setVisible(false);
        Menu help = new Menu(tr("menu.help"));
        // Pauta's order (DOCS-07): the palette, the documentation, the keys, updates, the logs, the
        // report, the conformance, About.
        help.getItems()
                .addAll(
                        paletteItem,
                        barItem("help.documentation"),
                        barItem("help.keyboardShortcuts"),
                        new SeparatorMenuItem(),
                        barItem("help.checkForUpdates"),
                        downloadUpdateItem,
                        skipUpdateItem,
                        new SeparatorMenuItem(),
                        barItem("view.messageLog"),
                        barItem("view.debugLog"),
                        barItem("help.reportProblem"),
                        new SeparatorMenuItem(),
                        barItem("help.pauta"),
                        barItem("help.about"));

        MenuBar bar = new MenuBar(file, torrent, view, help);
        // Each menu's chords start at one column, measured as it opens (MENU-02).
        for (Menu menu : bar.getMenus()) alignOnShowing(menu);
        bar.setUseSystemMenuBar(true);
        menuBar = bar;
        return bar;
    }

    /**
     * The Torrent menu and the context menu show the same items in the same order: rows of the
     * menu bar ({@code bar}) or of a right-click menu.
     */
    private List<MenuItem> torrentItems(boolean bar) {
        java.util.function.Function<String, MenuItem> row = bar ? this::barItem : this::menuItem;
        List<MenuItem> items = new ArrayList<>();
        for (String id : List.of(
                "torrent.pauseResume",
                "torrent.forceResume",
                "torrent.recheck",
                "torrent.reannounce",
                "torrent.sequential",
                "torrent.superSeed",
                "torrent.limits",
                "torrent.rename")) {
            items.add(row.apply(id));
        }
        items.add(queueMenu(bar));
        items.add(row.apply("torrent.setLocation"));
        items.add(row.apply("torrent.chooseFiles"));
        items.add(new SeparatorMenuItem());
        items.add(categoryMenu(bar));
        items.add(row.apply("torrent.editTags"));
        items.add(new SeparatorMenuItem());
        for (String id : List.of(
                "torrent.copyName",
                "torrent.copyHash",
                "torrent.copyMagnet",
                "torrent.copyUpdatableLink",
                "torrent.export",
                "torrent.newVersion",
                "torrent.openFolder")) {
            items.add(row.apply(id));
        }
        items.add(new SeparatorMenuItem());
        for (String id : List.of("torrent.remove", "torrent.removeWithData")) items.add(row.apply(id));
        return items;
    }

    /** Queue as a submenu: the four moves, hidden with the whole submenu for an engine without a queue. */
    private Menu queueMenu(boolean bar) {
        Menu menu = new Menu(tr("menu.torrent.queue"));
        if (bar) {
            MenuRow.submenu(menu, menuIcon(Icons.forCommand("queue")), systemMenu);
            alignOnShowing(menu);
        } else {
            menu.setGraphic(menuIcon(Icons.forCommand("queue")));
        }
        for (String id : QUEUE_COMMANDS) menu.getItems().add(bar ? barItem(id) : menuItem(id));
        menu.disableProperty().bind(Bindings.not(command("torrent.queue.top").enabled()));
        menu.visibleProperty().bind(menu.getItems().get(0).visibleProperty());
        return menu;
    }

    /**
     * Set Category as a submenu: the categories that exist, with the selection's current one
     * checked, then None and New Category…. Rebuilt each time it opens, since the list changes.
     */
    private Menu categoryMenu(boolean bar) {
        Menu menu = new Menu(tr("menu.torrent.setCategory"));
        if (bar) MenuRow.submenu(menu, menuIcon(Icons.forCommand("torrent.setCategory")), systemMenu);
        else menu.setGraphic(menuIcon(Icons.forCommand("torrent.setCategory")));
        fullOnlyItems.add(menu);
        menu.disableProperty().bind(Bindings.not(command("torrent.setCategory").enabled()));
        menu.setOnShowing(e -> {
            List<Torrent> selected = selectedTorrents();
            List<MenuItem> items = new ArrayList<>();
            for (Category c : labels.categories()) {
                boolean on = !selected.isEmpty()
                        && selected.stream().allMatch(t -> t.category().equals(c.name()));
                MenuItem item;
                if (bar) {
                    MenuRow choice = MenuRow.toggle(null, systemMenu);
                    choice.setTitle(c.name());
                    choice.setSelected(on);
                    item = choice.item();
                } else {
                    CheckMenuItem check = new CheckMenuItem(c.name());
                    check.setSelected(on);
                    item = check;
                }
                item.setOnAction(a -> setCategory(c.name()));
                items.add(item);
            }
            if (!items.isEmpty()) items.add(new SeparatorMenuItem());
            MenuItem none = plainRow(noneChoice(), bar);
            none.setOnAction(a -> setCategory(""));
            MenuItem fresh = plainRow(newChoice(), bar);
            fresh.setOnAction(a -> newCategory());
            items.add(none);
            items.add(fresh);
            menu.getItems().setAll(items);
            if (bar) MenuRow.alignColumns(menu.getItems());
        });
        // Never empty, or the submenu arrow has nothing to open and some platforms drop it.
        menu.getItems().add(plainRow(noneChoice(), bar));
        return menu;
    }

    /** A row with a title and no command (a category's choice): drawn as the bar's rows are, or plain. */
    private MenuItem plainRow(String title, boolean bar) {
        if (!bar) return new MenuItem(title);
        MenuRow row = MenuRow.of(null, systemMenu);
        row.setTitle(title);
        return row.item();
    }

    /** Lines up {@code menu}'s chord column each time it opens, after anything else it does then. */
    private static void alignOnShowing(Menu menu) {
        menu.addEventHandler(Menu.ON_SHOWING, e -> MenuRow.alignColumns(menu.getItems()));
    }

    private ContextMenu buildContextMenu() {
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(torrentItems(false));
        torrentMenus.add(menu);
        return menu;
    }

    // ---- layout ---------------------------------------------------------------------------------

    @Initializer // from the constructor
    private VBox buildCenter() {
        table.visibleProperty().bind(Bindings.isNotEmpty(rows.list()));
        table.managedProperty().bind(table.visibleProperty());
        // The first torrent makes the table appear; it takes the focus then, unless the person is
        // typing a filter at that moment.
        table.visibleProperty().addListener((o, was, now) -> {
            if (now && !filter.isFocused() && !searchShowing() && !rssShowing()) table.requestFocus();
        });
        centre = new StackPane(table);
        // The filter bar heads the list's side of the split, so a detail pane on the right runs
        // the full height beside both, and one at the bottom sits under both as it always did.
        VBox listColumn = new VBox(buildFilterBar(), centre);
        VBox.setVgrow(centre, Priority.ALWAYS);
        split = new SplitPane(listColumn);
        split.getStyleClass().add("transfers-split");
        split.getDividers().addListener((javafx.collections.ListChangeListener<SplitPane.Divider>) c -> {
            while (c.next()) {
                for (SplitPane.Divider d : c.getAddedSubList())
                    d.positionProperty().addListener(o -> dividerSettle.playFromStart());
            }
        });

        // The pane follows the selection: one torrent shows it, anything else clears it.
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<TorrentRow>)
                c -> {
                    var selected = table.getSelectionModel().getSelectedItems();
                    detailId = selected.size() == 1 ? selected.get(0).id() : null;
                    // The Speed tab's full history starts with the first selection, from the short one
                    // every torrent keeps, so the tab has the last two minutes to show at once.
                    if (detailId != null) session.follow(detailId);
                    if (detailId == null && detailWanted) detail.clear();
                    refreshDetailNow();
                });
        // A tab asks for its own parts, and at once: a switch does not wait for the next tick.
        detail.setOnTabShown(tab -> {
            detailParts = DetailParts.of(tab);
            refreshDetailNow();
        });
        detail.selectTab(settings.get(Settings.DETAIL_TAB, "overview"));
        detailParts = DetailParts.of(detail.activeTab());
        detail.setOnFilePriority((index, priority) -> {
            String id = detailId;
            if (id == null) return;
            onTorrentUndoable("status.prioritySet", id, (e, t) -> {
                com.torrenta.engine.Priority was = filePriority(e, t, index);
                e.setFilePriority(t, index, priority);
                return was == null || was == priority ? null : eng -> eng.setFilePriority(t, index, was);
            });
        });
        detail.setOnOpenFile(row -> {
            Torrent t = detailTorrent();
            if (t != null)
                opener.accept(Path.of(t.savePath()).resolve(row.path()).toUri().toString());
        });
        detail.setOnStream(row -> streamFile(row, true));
        detail.setOnCopyStream(row -> streamFile(row, false));
        detail.setOnOpenFolder(row -> {
            Torrent t = detailTorrent();
            if (t == null || t.savePath() == null || t.savePath().isBlank()) return;
            Path savePath = Path.of(t.savePath());
            // A folder no piece has reached is not on the disk yet: the nearest one above it opens.
            // Looking is disk I/O (a network mount can stall), so it is not done on the FX thread.
            Thread.ofVirtual().name("open-folder").start(() -> {
                String uri = FileRows.nearestFolder(
                                savePath, FileRows.folderOf(savePath, row), java.nio.file.Files::isDirectory)
                        .toUri()
                        .toString();
                Platform.runLater(() -> opener.accept(uri));
            });
        });
        detail.setOnRename((row, name) -> {
            String id = detailId;
            if (id != null) onTorrent("status.fileRenamed", id, (e, t) -> e.renamePath(t, row.path(), name));
        });
        detail.setOnAddTrackers(urls -> {
            String id = detailId;
            if (id != null) onTorrent("status.trackersAdded", id, (e, t) -> e.addTrackers(t, urls));
        });
        detail.setOnAddWebSeeds(urls -> {
            String id = detailId;
            if (id != null) onTorrent("status.webSeedsAdded", id, (e, t) -> e.addWebSeeds(t, urls));
        });
        // Asked first (Pauta CONF-01): neither comes back by Undo, and a private tracker's URL
        // carries a passkey nobody remembers.
        detail.setOnRemoveWebSeed(url -> {
            String id = detailId;
            if (id != null && RemoveConfirm.ask(stage, RemoveConfirm.Kind.WEB_SEED, url))
                onTorrent("status.webSeedRemoved", id, (e, t) -> e.removeWebSeed(t, url));
        });
        detail.setOnRemoveTracker(url -> {
            String id = detailId;
            if (id != null && RemoveConfirm.ask(stage, RemoveConfirm.Kind.TRACKER, url))
                onTorrent("status.trackerRemoved", id, (e, t) -> e.removeTracker(t, url));
        });
        detail.setOnReannounce(() -> {
            String id = detailId;
            if (id != null) onTorrent("status.reannounced", id, (e, t) -> e.reannounce(t));
        });
        Platform.runLater(this::applyDetailPlace);
        // The sidebar runs the full height beside the filter bar, the list and the detail pane, on
        // the side the settings name; hidden and unmanaged together, so View → Sidebar gives the
        // width back to the list.
        sidebar = new Sidebar(this::onSidebarChoice, this::onSidebarCollapse, () -> table.requestFocus(), width -> {
            settings.setSidebarWidth(width);
            settings.saveLater();
        });
        sidebar.setSidebarWidth(settings.sidebarWidth(SidebarWidth.DEFAULT));
        sidebar.setViewActions(viewActions);
        sidebar.managedProperty().bind(sidebar.visibleProperty());
        sidebar.setVisible(settings.sidebar());
        sidebar.setCollapsed(settings.sidebarCollapsed().stream()
                .map(key -> SidebarFilter.Axis.valueOf(key.toUpperCase(java.util.Locale.ROOT)))
                .collect(java.util.stream.Collectors.toCollection(
                        () -> java.util.EnumSet.noneOf(SidebarFilter.Axis.class))));
        sidebar.visibleProperty().addListener((o, was, now) -> {
            settings.setSidebar(now);
            settings.saveLater();
        });
        refreshSidebar(List.of());
        sidebarSelection = SidebarSelection.parse(
                settings.sidebarChoice("status"),
                settings.sidebarChoice("category"),
                settings.sidebarChoice("tag"),
                settings.sidebarChoice("tracker"),
                settings.sidebarChoice("view"));
        sidebar.select(sidebarSelection);
        viewChosen.set(sidebarSelection.view().kind() == SidebarFilter.Kind.VIEW);
        applyFilters();
        transfersFrame = new BorderPane(split);
        placeSidebar(SidebarPlace.of(true, settings.sidebarSide()));
        transfersView = transfersFrame;
        // The views share the centre: the one showing is visible and managed, the others neither,
        // so the transfers look exactly as they did while Search or RSS is away.
        searchPane = new SearchPane(new SearchHost(), settings);
        rssPane = new RssPane(new RssHost(), rss, settings);
        panes.put(View.TRANSFERS, transfersView);
        panes.put(View.SEARCH, searchPane);
        panes.put(View.RSS, rssPane);
        StackPane centre2 = new StackPane(transfersFrame, searchPane, rssPane);
        VBox.setVgrow(centre2, Priority.ALWAYS);
        viewStrip = new ViewStrip(this::show);
        // Built on the first right-click: the commands come after the centre.
        viewStrip.setMenu(
                () -> new ContextMenu(menuItem("view.transfers"), menuItem("view.search"), menuItem("view.rss")));
        place(View.TRANSFERS);
        return new VBox(viewStrip, centre2);
    }

    // ---- the Search tab -------------------------------------------------------------------------

    /** What the Search tab asks of the window. */
    private final class SearchHost implements SearchPane.Host {
        @Override
        public List<SearchProvider> enabledProviders() {
            List<SearchProvider> out = new ArrayList<>();
            for (TorznabEndpoint e : searchStore.enabled()) out.add(new TorznabProvider(e, searchClient));
            Set<String> off = settings.disabledSearchDefinitions();
            for (var d : definitionStore.definitions()) {
                if (!off.contains(d.id())) out.add(new DeclarativeProvider(d, searchClient));
            }
            return out;
        }

        @Override
        public void openProviderSettings() {
            settingsWindow().showSearchProviders(stage);
        }

        @Override
        public void add(SearchResult result) {
            addFromSearch(result);
        }

        @Override
        public void openDetail(String url) {
            if (!url.isEmpty()) opener.accept(url);
        }

        @Override
        public void copy(String text) {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            Clipboard.getSystemClipboard().setContent(content);
            setStatus(text.startsWith("magnet:") ? tr("status.copied.theMagnet") : tr("status.copied.theLink"));
        }

        @Override
        public void leave() {
            showTransfers();
        }
    }

    private boolean searchShowing() {
        return view == View.SEARCH;
    }

    // ---- the RSS tab ----------------------------------------------------------------------------

    /**
     * The fetch thread. A rule's add: the article's magnet, or its {@code .torrent} fetched, added
     * with the rule's save path, category and paused choice and the rest of the defaults; the
     * engine's refusal is the reason thrown.
     */
    /**
     * FX thread. The article's torrent added at once with the defaults, no dialog, and the article
     * marked downloaded: the context menu's Download.
     */
    private void downloadArticle(Article article) {
        Engine e = engine;
        if (e == null) {
            say("status.engineStarting");
            return;
        }
        String fetching = RssAdd.fetchingText(article);
        if (!fetching.isEmpty()) setStatus(fetching);
        AddDefaults defaults = addDefaults();
        Thread.ofVirtual().name("rss-download").start(() -> {
            try {
                AddRequest.Source source = session.resolve(RuleAdd.sourceOf(article, new TorrentFetch()::fetch));
                Torrent added = session.add(e, defaults.withoutAsking(source));
                rss.markDownloaded(article.feedId(), article.identity());
                Platform.runLater(() -> say("status.added", added.name()));
            } catch (UnsafeContent.Refused refused) {
                reportFromWorker(EngineEvent.session(EngineEvent.Level.WARNING, refused.line()));
            } catch (EngineException | IOException | RuntimeException ex) {
                String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                Platform.runLater(() -> setStatus(message));
            }
        });
    }

    /** What the RSS tab asks of the window. */
    private final class RssHost implements RssPane.Host {
        @Override
        public void add(Article article) {
            addFromArticle(article);
        }

        @Override
        public void download(Article article) {
            downloadArticle(article);
        }

        @Override
        public void createRule(Article article) {
            settingsWindow().show(stage);
            settingsWindow().createRuleFromTitle(article.displayTitle());
        }

        @Override
        public void openLink(String url) {
            if (!url.isEmpty()) opener.accept(url);
        }

        @Override
        public void copy(String text) {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            Clipboard.getSystemClipboard().setContent(content);
            setStatus(text.startsWith("magnet:") ? tr("status.copied.theMagnet") : tr("status.copied.theLink"));
        }

        @Override
        public void say(String text) {
            setStatus(text);
        }

        @Override
        public void leave() {
            showTransfers();
        }
    }

    private boolean rssShowing() {
        return view == View.RSS;
    }

    /** Ctrl+R: the RSS view in place of the transfers, the articles focused. */
    private void showRss() {
        show(View.RSS);
    }

    // ---- the views ------------------------------------------------------------------------------

    /**
     * Show one view in the centre and give it the focus: the transfers' list, Search's query, the
     * RSS articles (the feeds while there are none). The menu, the chords, Ctrl+Tab and the strip
     * all come here.
     */
    private void show(View wanted) {
        if (!SimpleMode.viewShown(wanted, simpleOn.get())) return;
        if (wanted == View.SEARCH) refreshSearchDefinitions();
        place(wanted);
        switch (wanted) {
            case TRANSFERS -> table.requestFocus();
            case SEARCH -> searchPane.focusQuery();
            case RSS -> rssPane.focusDefault();
        }
    }

    /** The view's pane shown and managed, the others neither, and the strip marked; no focus. */
    private void place(View wanted) {
        view = wanted;
        panes.forEach((v, pane) -> {
            boolean on = v == wanted;
            pane.setVisible(on);
            pane.setManaged(on);
        });
        viewStrip.select(wanted);
    }

    /** FX thread: every definition file that did not load, said once in the log. */
    private void reportDefinitionProblems() {
        for (DefinitionStore.Entry entry : definitionStore.problems()) {
            if (reportedDefinitionProblems.add(entry.problem()))
                log.add(EngineEvent.session(EngineEvent.Level.WARNING, tr("log.definitionSkipped", entry.problem())));
        }
    }

    /** Ctrl+Shift+F: the Search view in place of the transfers, the query field focused. */
    private void showSearch() {
        show(View.SEARCH);
    }

    /** Clear Search Results, from the palette: the tab emptied and shown, the query focused. */
    private void clearSearch() {
        searchPane.clear();
        show(View.SEARCH);
    }

    /** The folder is re-read when Search opens, so a definition dropped in is a chip at once. */
    private void refreshSearchDefinitions() {
        // The folder listed and the changed files read on a virtual thread (PERF-01).
        OffFx.run("definitions-refresh", () -> {
            if (!definitionStore.refresh()) return;
            OffFx.back(() -> {
                reportDefinitionProblems();
                searchPane.reloadProviders();
                if (sync != null) sync.markDirty();
            });
        });
    }

    /** Escape in the query or the articles, the strip, the menu: the transfers back, as they were. */
    private void showTransfers() {
        show(View.TRANSFERS);
    }

    /** Where the focus is in the view showing, for the capture's {@code view=} line. */
    private String focusForCapture() {
        // The scene's focus owner, not isFocused(): a capture's window may never get the desktop's
        // focus, and a node is "focused" only while its window is.
        javafx.scene.Node owner = stage.getScene().getFocusOwner();
        return switch (view) {
            case TRANSFERS -> owner == table ? "table" : owner == filter ? "filter" : "other";
            case SEARCH -> searchPane.focusForCapture(owner);
            case RSS -> rssPane.focusForCapture(owner);
        };
    }

    /** The keys the active keymap gives the palette: its line, page and cancel chords (PAL-06, PAL-07). */
    private PaletteKeys paletteKeys() {
        return PaletteKeys.of(Keymap.load(settings.keymap(), Keybindings.MAC), Keybindings.MAC);
    }

    /**
     * Every chord in force, as the menus show them: each command's, and the palette's own moving and
     * cancelling keys. The palette's help chord is the first candidate none of these takes (PAL-08).
     */
    private java.util.Set<String> chordsInForce() {
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (Command c : commands) if (!c.hint().isEmpty()) taken.add(c.hint());
        PaletteKeys keys = paletteKeys();
        for (var chord : keys.moveChords()) taken.add(chord.getDisplayText());
        var cancel = keys.cancelChord();
        if (cancel != null) taken.add(cancel.getDisplayText());
        for (var chord : keys.pageDown()) taken.add(chord.getDisplayText());
        for (var chord : keys.pageUp()) taken.add(chord.getDisplayText());
        return taken;
    }

    /** Every registered command, as the palette lists them: the command sweep's (QUAL-11). */
    List<Command> commandsForTest() {
        return offeredCommands();
    }

    /** The palette, for a test that drives it. */
    CommandPalette paletteForTest() {
        return palette;
    }

    /** The view that is showing takes the focus back: after a dialog, after the palette. */
    private void focusList() {
        switch (view) {
            case TRANSFERS -> table.requestFocus();
            case SEARCH -> searchPane.focusResults();
            case RSS -> rssPane.focusArticles();
        }
    }

    /** An engine action on one torrent by id. */
    private interface IdAction {
        void apply(Engine engine, String id) throws EngineException;
    }

    /** {@code key} names the status sentence for success; the torrent's name is its one placeholder. */
    /** An action on one torrent by id that hands back how to take it back; null when there is nothing to. */
    private interface UndoableIdAction {
        UndoStack.@Nullable Undo apply(Engine engine, String id) throws EngineException;
    }

    /** {@link #onTorrent}, keeping how to take it back under the outcome's words. */
    private void onTorrentUndoable(String key, String id, UndoableIdAction action) {
        if (engine == null) return;
        Engine e = engine;
        TorrentRow row = rows.get(id);
        String name = row == null ? id : row.torrent().name();
        Thread.ofVirtual().name("engine-detail-action").start(() -> {
            try {
                UndoStack.Undo inverse = action.apply(e, id);
                String text = tr(key, name);
                Platform.runLater(() -> {
                    setStatus(text);
                    if (inverse != null) remember(text, inverse);
                });
            } catch (EngineException ex) {
                String text = ex.getMessage();
                Platform.runLater(() -> setStatus(text));
            }
        });
    }

    /** A file's priority as the engine has it now, or null when the file is not there. On a worker. */
    private static com.torrenta.engine.@Nullable Priority filePriority(Engine e, String id, int index)
            throws EngineException {
        return e.detail(id, Set.of(TorrentDetail.Part.FILES)).files().stream()
                .filter(f -> f.index() == index)
                .map(TorrentDetail.FileStatus::priority)
                .findFirst()
                .orElse(null);
    }

    private void onTorrent(String key, String id, IdAction action) {
        if (engine == null) return;
        Engine e = engine;
        TorrentRow row = rows.get(id);
        String name = row == null ? id : row.torrent().name();
        Thread.ofVirtual().name("engine-detail-action").start(() -> {
            String text;
            try {
                action.apply(e, id);
                text = tr(key, name);
            } catch (EngineException ex) {
                text = ex.getMessage();
            }
            String outcome = text;
            Platform.runLater(() -> setStatus(outcome));
        });
    }

    /**
     * The omnibox: one box that filters (words and {@code key:value} chips), runs a command after
     * a {@code >}, and adds what is pasted into it. {@link Omnibox} holds the rules; this draws it.
     */
    private HBox buildFilterBar() {
        filter.setPromptText(tr("window.filter.prompt"));
        Accessible.name(filter, tr("window.filter.prompt"));
        // Not traversable: the scene hands initial focus to the first traversable node, and while
        // the table is hidden (no torrents yet) that would be this box, so every keystroke on a
        // fresh launch would land in the filter. Ctrl+K reaches it; Tab does not need to.
        filter.setFocusTraversable(false);
        filter.textProperty().addListener((o, was, text) -> onOmniboxTyped(was, text));
        filter.setOnKeyPressed(this::onOmniboxKey);
        chipRow.setAlignment(Pos.CENTER_LEFT);
        chipRow.setVisible(false);
        chipRow.managedProperty().bind(chipRow.visibleProperty());
        HBox.setHgrow(filter, Priority.ALWAYS);
        // The box the redesign draws: a lens, the field with no chrome of its own, and the chord as
        // a key badge, read from the same chord the command and the menu use.
        Label badge = new Label(Chords.of("filter.focus").getDisplayText());
        badge.getStyleClass().add("key-badge");
        badge.managedProperty().bind(badge.visibleProperty());
        filterBadge = badge;
        HBox box = new HBox(Icons.find(), chipRow, filter, badge);
        box.getStyleClass().add("filter-box");
        box.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(box, Priority.ALWAYS);
        HBox bar = new HBox(box);
        bar.setPadding(new Insets(6, 8, 6, 8));
        bar.getStyleClass().add("filter-bar");
        return bar;
    }

    /**
     * Every filter at once: the box's query and the sidebar's choices (status, category, tag,
     * tracker). Package-private for tests.
     */
    static java.util.function.Predicate<TorrentRow> rowFilter(String text, SidebarSelection sidebar) {
        return rowFilter(text, sidebar, java.time.Instant.now().getEpochSecond());
    }

    /** {@link #rowFilter(String, SidebarSelection)} with the clock that {@code added<7d} counts from. */
    static java.util.function.Predicate<TorrentRow> rowFilter(String text, SidebarSelection sidebar, long now) {
        return rowFilter(text, sidebar, List.of(), now);
    }

    /** {@link #rowFilter(String, SidebarSelection)} with the saved views a chosen one is read from. */
    static java.util.function.Predicate<TorrentRow> rowFilter(
            String text, SidebarSelection sidebar, List<com.torrenta.store.SavedView> views) {
        return rowFilter(text, sidebar, views, java.time.Instant.now().getEpochSecond());
    }

    /**
     * Every filter, the chosen saved view's query among them: the box, the view, the sidebar's
     * sections, all of them at once. A view chosen and since deleted filters nothing.
     */
    static java.util.function.Predicate<TorrentRow> rowFilter(
            String text, SidebarSelection sidebar, List<com.torrenta.store.SavedView> views, long now) {
        FilterQuery query = FilterQuery.parse(text, now);
        SidebarSelection s = sidebar == null ? SidebarSelection.ALL : sidebar;
        FilterQuery view = viewQuery(s.view(), views, now);
        return row -> query.matches(row.torrent()) && view.matches(row.torrent()) && s.matches(row.torrent());
    }

    /** The chosen view's query; {@link FilterQuery#EMPTY} when none is chosen or it is gone. */
    static FilterQuery viewQuery(SidebarFilter chosen, List<com.torrenta.store.SavedView> views, long now) {
        if (chosen.kind() != SidebarFilter.Kind.VIEW) return FilterQuery.EMPTY;
        return views.stream()
                .filter(v -> v.slug().equals(chosen.value()))
                .findFirst()
                .map(v -> FilterQuery.parse(v.query(), now))
                .orElse(FilterQuery.EMPTY);
    }

    /** The filter of what shows: the Search tab's results filter once it has results, else the omnibox. */
    private void focusFilter() {
        if (searchShowing() && searchPane.focusFilter()) return;
        filter.requestFocus();
        filter.selectAll();
    }

    /** Every keystroke in the field goes through the value; the field is then redrawn from it. */
    private void onOmniboxTyped(String was, String text) {
        if (settingFilter) return;
        Omnibox next = omnibox.typed(text, java.time.Instant.now().getEpochSecond());
        if (next.mode() == Omnibox.Mode.COMMAND) {
            // The prefix typed: the palette is the command box, and takes what followed it.
            setOmnibox(next.withText(""));
            palette.show(offeredCommands(), next.commandQuery());
            return;
        }
        if (next.mode() == Omnibox.Mode.ADD && Omnibox.pasted(was, text)) {
            setOmnibox(next.withText(""));
            addInput(text.trim());
            return;
        }
        setOmnibox(next);
    }

    private void onOmniboxKey(KeyEvent e) {
        switch (e.getCode()) {
            case BACK_SPACE -> {
                if (filter.getText().isEmpty() && !omnibox.chips().isEmpty()) {
                    setOmnibox(omnibox.backspaceOnEmpty());
                    e.consume();
                }
            }
            case ESCAPE -> {
                // One layer: a box with something in it empties; an empty one gives the list back.
                if (!omnibox.isEmpty()) setOmnibox(Omnibox.EMPTY);
                else table.requestFocus();
                e.consume();
            }
            case ENTER -> {
                if (omnibox.mode() == Omnibox.Mode.ADD) {
                    String input = filter.getText().trim();
                    setOmnibox(omnibox.withText(""));
                    addInput(input);
                } else {
                    // The matches are what the box was for: Enter hands them over, all selected,
                    // so the next key (Space, Delete, Ctrl+T …) acts on every one of them.
                    if (!omnibox.isEmpty()) table.getSelectionModel().selectAll();
                    table.requestFocus();
                }
                e.consume();
            }
            default -> {}
        }
    }

    /** The value changed: the field, the chips and the list follow it. */
    private void setOmnibox(Omnibox next) {
        omnibox = next;
        if (!filter.getText().equals(next.text())) {
            settingFilter = true;
            try {
                filter.setText(next.text());
                filter.positionCaret(next.text().length());
            } finally {
                settingFilter = false;
            }
        }
        List<FilterQuery.Chip> chips = next.chipViews(java.time.Instant.now().getEpochSecond());
        chipRow.getChildren().clear();
        for (int i = 0; i < chips.size(); i++) {
            FilterQuery.Chip chip = chips.get(i);
            ActionLabel label = new ActionLabel(chip.label());
            label.getStyleClass().add("filter-chip");
            if (!chip.valid()) label.getStyleClass().add("invalid");
            label.setTooltip(Tooltips.of(chip.valid() ? chip.term() : tr("omnibox.chip.notUnderstood", chip.term())));
            int index = i;
            label.setAction(() -> setOmnibox(omnibox.removeChip(index)));
            chipRow.getChildren().add(label);
        }
        chipRow.setVisible(!chips.isEmpty());
        applyFilters();
    }

    /** Escape on the list peels one layer: the filter first, then the selection. */
    private boolean escapeOnList() {
        return switch (Actions.escape(
                !omnibox.isEmpty(), !table.getSelectionModel().isEmpty())) {
            case CLEAR_FILTER -> {
                setOmnibox(Omnibox.EMPTY);
                yield true;
            }
            case CLEAR_SELECTION -> {
                table.getSelectionModel().clearSelection();
                yield true;
            }
            case NOTHING -> false;
        };
    }

    private TableView<TorrentRow> buildTable() {
        // Sorted over filtered over the live rows: the table's comparator drives the sort, and the
        // tick's one update change (TorrentRows) re-filters and re-sorts once, without a sort() call.
        SortedList<TorrentRow> sorted = new SortedList<>(filtered);
        TableView<TorrentRow> table = new TableView<>(sorted);
        Accessible.name(table, tr("a11y.torrents"));
        // The rows' own comparator, not the table's: JavaFX's compares two rows by calling each
        // sort column's cell value factory (a binding, a RowView, a StatusLine per call), which
        // the tick's one re-sort ran O(n log n) times: measured 10-17 ms a tick sorted by Name at
        // 5,000 rows, 2-4 ms otherwise. Ours reads the snapshot straight (rowComparators). The
        // default sort policy wants the SortedList bound to the table's comparator itself and
        // reverts a header click otherwise; the mapped binding does the same job.
        sorted.comparatorProperty().bind(table.comparatorProperty().map(c -> rowComparator(table)));
        table.setSortPolicy(t -> true);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        // Widths are remembered, so they are not stretched to fit; the last column does not flex.
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setTableMenuButtonVisible(true);
        table.setPlaceholder(new Label(tr("window.table.noMatch")));
        table.getStyleClass().add("torrent-table");
        table.setOnKeyPressed(this::onTableKey);
        table.addEventFilter(KeyEvent.KEY_PRESSED, this::onTableChord);
        table.setRowFactory(t -> new StateRow());

        TableColumn<TorrentRow, RowView> name = nameColumn();
        TableColumn<TorrentRow, Double> progress =
                column("progress", tr("column.progress"), 110, true, Torrent::progress, Format::percent);
        progress.setCellFactory(ProgressBarTableCell.forTableColumn());
        table.getColumns()
                .addAll(List.of(
                        name,
                        column("size", tr("common.size"), 90, true, Torrent::size, v -> v == 0 ? "—" : Bytes.human(v)),
                        column("done", tr("column.done"), 90, false, Torrent::done, Bytes::human),
                        progress,
                        statusColumn(),
                        column("seeds", tr("column.seeds"), 70, true, Torrent::seeds, String::valueOf),
                        column("peers", tr("column.peers"), 70, true, Torrent::peers, String::valueOf),
                        column("down", tr("column.down"), 90, true, Torrent::downloadRate, Format::rate),
                        column("up", tr("column.up"), 90, true, Torrent::uploadRate, Format::rate),
                        column("eta", tr("column.eta"), 80, true, Format::etaSeconds, Format::eta),
                        column(
                                "ratio",
                                tr("column.ratio"),
                                70,
                                true,
                                t -> Format.ratioValue(t.uploaded(), t.downloaded()),
                                Format::ratio),
                        column("added", tr("column.added"), 130, false, Torrent::added, Format::dateTime),
                        column("completed", tr("column.completed"), 130, false, Torrent::completed, Format::dateTime),
                        column("tracker", tr("column.tracker"), 160, false, Torrent::tracker, Format::host),
                        column("category", tr("column.category"), 120, false, Torrent::category, s -> s),
                        column("tags", tr("column.tags"), 160, false, t -> Format.tags(t.tags()), s -> s),
                        column("path", tr("column.path"), 240, false, Torrent::savePath, s -> s),
                        column("queue", tr("column.queue"), 60, false, Torrent::queuePosition, Format::queuePosition)));

        Headers.uppercase(table);
        builtInLayout = ColumnLayout.format(ColumnMemory.capture(table));
        density = SimpleMode.density(Density.byId(settings.density(), Density.DEFAULT), simpleOn.get());
        columnsKey = SimpleMode.columnsKey(density, simpleOn.get());
        ColumnMemory.apply(table, ColumnLayout.parse(layoutFor(columnsKey)));
        styleForDensity(table);
        ColumnMemory.watch(table, () -> {
            settings.set(columnsKey, ColumnLayout.format(ColumnMemory.capture(table)));
            settings.saveLater();
        });
        return table;
    }

    /**
     * The layout remembered under a {@link SimpleMode#columnsKey}, else that place's default:
     * Simple mode's few, comfortable rows' own, compact's the columns as built.
     */
    private String layoutFor(String key) {
        String saved = settings.get(key, "");
        if (!saved.isBlank()) return saved;
        if (key.equals(Settings.TABLE_COLUMNS_SIMPLE)) return SimpleMode.COLUMNS;
        return key.equals(Settings.TABLE_COLUMNS) ? builtInLayout : Density.COMFORTABLE.defaultLayout();
    }

    private void styleForDensity(TableView<TorrentRow> t) {
        // A fixed row height at the interface zoom (WIN-12); compact rows size themselves.
        t.fixedCellSizeProperty().unbind();
        if (density.cellSize() > 0) UiZoom.bind(t.fixedCellSizeProperty(), density.cellSize());
        else t.setFixedCellSize(Region.USE_COMPUTED_SIZE);
        t.getStyleClass().removeAll("comfortable", "compact");
        t.getStyleClass().add(density.id());
    }

    /**
     * The rows and columns the saved density and Simple mode call for: the columns as they are now
     * are kept under the key being left, the next place's own come back, and the cells redraw. The
     * menu shows the saved density, which the mode never changes.
     */
    private void applyRows() {
        Density saved = Density.byId(settings.density(), Density.DEFAULT);
        densityItems.forEach((d, row) -> row.setSelected(d == saved));
        Density next = SimpleMode.density(saved, simpleOn.get());
        String key = SimpleMode.columnsKey(next, simpleOn.get());
        if (next == density && key.equals(columnsKey)) return;
        settings.set(columnsKey, ColumnLayout.format(ColumnMemory.capture(table)));
        density = next;
        columnsKey = key;
        styleForDensity(table);
        ColumnMemory.apply(table, ColumnLayout.parse(layoutFor(key)));
        // A refresh() reuses the cells, and a progress cell built at the other height keeps its
        // bar where that height put it; a new factory makes new cells.
        for (TableColumn<TorrentRow, ?> column : table.getColumns()) renewCells(column);
        table.refresh();
        settings.saveLater();
    }

    private static <T> void renewCells(TableColumn<TorrentRow, T> column) {
        var factory = column.getCellFactory();
        column.setCellFactory(c -> null);
        column.setCellFactory(factory);
    }

    /** From the menu or the palette: remembered, then applied. */
    private void chooseDensity(Density next) {
        settings.setDensity(next.id());
        settings.saveLater();
        applyRows();
    }

    /** Everything Settings → Appearance drives in this window. */
    private void applyAppearance() {
        applyStateColors();
        applySidebarPlace();
        applyDetailPlace();
        applyWindowStyle();
        applySimple();
        // The rows' density and columns follow an Appearance change whether or not the mode moved.
        applyRows();
    }

    /** Settings → General's Appearance rows as they apply: the test's. */
    void applyAppearanceForTest() {
        applyAppearance();
    }

    /**
     * The one appearance setting that cannot change live: the window's style is fixed once shown, so
     * a setting that disagrees with the window is said in the status bar instead. (The window
     * buttons follow the theme through {@link Theme#apply()}.)
     */
    private void applyWindowStyle() {
        boolean wanted = ExtendedWindow.enabled(settings.extendedWindow(), com.torrenta.Os.name());
        if (ExtendedWindow.restartNeeded(wanted, stage.getStyle() == StageStyle.EXTENDED)) {
            say("status.restartWindowStyle");
        }
    }

    private String paletteButtonName() {
        String chord = chordText("palette.show");
        return chord.isEmpty() ? tr("menu.view.commandPalette").replace("…", "") : tr("toolbar.palette.tooltip", chord);
    }

    // ---- key bindings ---------------------------------------------------------------------------

    /**
     * The chords a handler of the window's own fires, not a menu item: scene accelerators, by the
     * {@link Chords} name or command id they answer to. Set Category is a submenu, and a submenu
     * carries no accelerator; Ctrl+1, 2, 3 show each view by its place on the strip, beside the
     * views' own chords, which the menus keep showing.
     */
    private Map<String, Runnable> sceneActions() {
        Map<String, Runnable> actions = new java.util.LinkedHashMap<>();
        actions.put("filter.find", this::focusFilter);
        actions.put("palette.metaX", () -> palette.show(offeredCommands()));
        actions.put("filter.focus", this::focusFilter);
        actions.put("palette.show", () -> palette.show(offeredCommands()));
        actions.put("view.eventLog", () -> logWindow().show());
        actions.put("view.statistics", () -> statsWindow().show());
        actions.put("view.messageLog", messagePopup::toggle);
        actions.put("file.addFromClipboard", this::addFromClipboard);
        actions.put("torrent.setCategory", this::chooseCategoryByChord);
        for (View v : View.values()) actions.put(Chords.viewName(v), () -> show(v));
        return actions;
    }

    /** The chords the scene's key filters read for themselves ({@link #matches}): they never enter a text field. */
    private static boolean byFilter(String id) {
        return id.equals("edit.undo")
                || id.equals("view.next")
                || id.equals("view.previous")
                || id.startsWith("filter.savedView.");
    }

    /** The chord {@code id} is on now, or null for none. */
    private @Nullable KeyCombination chord(String id) {
        return keyChords.get(id);
    }

    /** The chord {@code id} is on now as the platform writes it, or empty for none. */
    private String chordText(String id) {
        KeyCombination c = chord(id);
        return c == null ? "" : c.getDisplayText();
    }

    /** Whether {@code e} is the chord {@code id} is on now. */
    private boolean matches(String id, KeyEvent e) {
        KeyCombination c = chord(id);
        return c != null && c.match(e);
    }

    /**
     * Every command the Keyboard page lists, under the menu it lives in, on the chord the keymap in
     * force gives it: the {@link Chords} table in its order (Select All, the list's own key, left
     * out), then every other command, which has none unless the keymap or the user gives it one. After the menus, which say where
     * a command is.
     */
    private List<Keybindings.Command> keyboardCommands() {
        Map<MenuItem, String> idOfItem = new java.util.IdentityHashMap<>();
        commandItems.forEach((id, items) -> items.forEach(item -> idOfItem.put(item, id)));
        // Each command's menu and its place there, in the menus' order.
        Map<String, String> menuOf = new LinkedHashMap<>();
        for (Menu menu : menuBar.getMenus()) collectMenu(menu, menu.getText(), idOfItem, menuOf);
        List<String> placed = new ArrayList<>(menuOf.keySet());
        Map<String, String> tableGroups =
                Map.of("file", tr("menu.file"), "torrent", tr("menu.torrent"), "view", tr("menu.view"));
        String other = tr("settings.keys.group.other");
        List<Keybindings.Command> out = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        // The keymap's chords are the defaults the user's own are laid over (KBD-11).
        Keymap keymap = Keymap.load(settings.keymap(), Keybindings.MAC);
        Chords.rebindable(keymap).forEach((id, chord) -> {
            String table = Chords.group(id);
            String group = menuOf.getOrDefault(id, table == null ? other : tableGroups.getOrDefault(table, other));
            out.add(new Keybindings.Command(id, group, keyLabel(id), chord));
            listed.add(id);
        });
        for (Command c : baseCommands) {
            if (listed.contains(c.id()) || Chords.fixed().containsKey(c.id())) continue;
            out.add(new Keybindings.Command(
                    c.id(), menuOf.getOrDefault(c.id(), other), c.label(), keymap.chord(c.id())));
            listed.add(c.id());
        }
        // Under each menu in turn, File first, and in the menu's own order within it; what is on
        // no menu after, in the table's order (the sort is stable).
        List<String> groups = new ArrayList<>();
        for (Menu menu : menuBar.getMenus()) groups.add(menu.getText());
        groups.add(other);
        List<Keybindings.Command> sorted = new ArrayList<>(out);
        sorted.sort(java.util.Comparator.<Keybindings.Command>comparingInt(k -> groups.indexOf(k.group()))
                .thenComparingInt(k -> placed.contains(k.id()) ? placed.indexOf(k.id()) : Integer.MAX_VALUE));
        return sorted;
    }

    private static void collectMenu(
            Menu menu, String title, Map<MenuItem, String> idOfItem, Map<String, String> menuOf) {
        for (MenuItem item : menu.getItems()) {
            String id = idOfItem.get(item);
            if (id != null) menuOf.putIfAbsent(id, title);
            if (item instanceof Menu sub) collectMenu(sub, title, idOfItem, menuOf);
        }
    }

    /** What the Keyboard page calls a table entry: the command's label, or the entry's own words. */
    private String keyLabel(String id) {
        for (Command c : baseCommands) if (c.id().equals(id)) return c.label();
        if (id.equals("palette.show")) return tr("menu.view.commandPalette").replace("…", "");
        if (id.equals("filter.find")) return tr("settings.keys.filterFind");
        if (id.equals("palette.metaX")) return tr("settings.keys.paletteMetaX");
        for (View v : View.values()) if (id.equals(Chords.viewName(v))) return tr("settings.keys.view", v.label());
        if (id.startsWith("filter.savedView."))
            return tr("settings.keys.savedView", id.substring("filter.savedView.".length()));
        return id;
    }

    /**
     * Puts every command on the chord the user's key bindings give it, live: the commands (so the
     * palette, the detail pane and the table's own chords read the new ones), every menu item's
     * accelerator, the scene's accelerators and filters, and everything that names a chord in
     * words (toolbar, view strip, filter badge, welcome, undo offer).
     *
     * <p>Menu accelerators are taken off before any is put back on: JavaFX takes an item's old
     * chord out of the scene when it changes, which would take it from an item that had just moved
     * onto it.
     */
    private void applyKeybindings() {
        Scene scene = host.getScene();
        List<Keybindings.Command> keyboard = keyboardCommands();
        Map<String, @Nullable KeyCombination> withFixed = new java.util.LinkedHashMap<>(
                Keybindings.resolve(Keybindings.defaults(keyboard), settings.keyBindings(), Keybindings.MAC));
        withFixed.putAll(Chords.fixed());
        keyChords = java.util.Collections.unmodifiableMap(withFixed);
        commands = baseCommands.stream()
                .map(c -> Chords.fixed().containsKey(c.id())
                        ? c
                        : c.rebound(
                                chord(c.id()),
                                c.accelerator() == null && Chords.all().containsKey(c.id())))
                .toList();

        if (scene != null) {
            for (KeyCombination k : sceneChords) scene.getAccelerators().remove(k);
        }
        sceneChords.clear();
        // No row fires a chord (MENU-02): a bar row shows it in its chord cell, a right-click row as
        // its accelerator's text, a hint that never matches (MENU-15); the scene fires every chord.
        commandItems.forEach((id, items) -> {
            KeyCombination shown = command(id).menuAccelerator();
            items.forEach(item -> {
                if (MenuRow.of(item) == null) item.setAccelerator(shown);
            });
        });
        barRows.forEach(
                (id, list) -> list.forEach(row -> row.setChord(command(id).hint())));
        if (scene != null) {
            Map<String, Runnable> actions = sceneActions();
            actions.forEach((id, action) -> putSceneChord(scene, chord(id), () -> {
                // These run their action, not a command, so Simple mode's gate is asked here.
                if (simpleAllows(id)) action.run();
            }));
            for (Command c : commands) {
                String id = c.id();
                if (actions.containsKey(id) || byFilter(id) || Chords.fixed().containsKey(id)) continue;
                // No menu row carries an accelerator (MENU-02): the scene is where every chord lives.
                putSceneChord(scene, c.accelerator(), () -> {
                    Command now = command(id);
                    if (now.enabled().get()) now.run().run();
                });
            }
        }

        commandButtons.forEach((id, button) -> Icons.name(button, toolName(command(id))));
        if (paletteButton != null) Icons.name(paletteButton, paletteButtonName());
        // A keymap switch reaches the palette's chip, legend, keys and rows (PAL-09).
        palette.rebind(chordText("palette.show"), paletteKeys(), offeredCommands());
        palette.setHelp(PaletteKeys.helpChord(chordsInForce()), opener);
        // Every right-click row shows its command's chord as its menu opens (MENU-15).
        ContextMenus.setChords(id -> commands.stream()
                .filter(c -> c.id().equals(id))
                .findFirst()
                .map(Command::hint)
                .orElseGet(() -> chordText(id)));
        viewStrip.showChords(v -> chordText(Chords.viewName(v)));
        filterBadge.setText(chordText("filter.focus"));
        filterBadge.setVisible(!filterBadge.getText().isEmpty());
        undoOffer.setText(undoOfferText());
        detail.setCommands(
                id -> commands.stream().filter(c -> c.id().equals(id)).findFirst());
        if (welcome != null) {
            welcome.showChords(
                    WELCOME_KEYS.stream().map(k -> command(k.getKey()).hint()).toList(),
                    command("file.addFromClipboard").hint());
        }
        // The application menu's Settings shows the chord in words, with no key of its own (WIN-15).
        MacAppMenu.refresh();
    }

    private void putSceneChord(Scene scene, @Nullable KeyCombination chord, Runnable action) {
        if (chord == null) return;
        scene.getAccelerators().put(chord, action);
        sceneChords.add(chord);
    }

    /** The status bar's Undo, with its chord while it has one. */
    private String undoOfferText() {
        String chord = chordText("edit.undo");
        return chord.isEmpty() ? command("edit.undo").label() : tr("status.undo.offer", chord);
    }

    /**
     * The Name column's value: the name, plus what a comfortable row draws under it. A value, not
     * the snapshot, so the cell redraws exactly when what it shows changes (the stall clock moves a
     * sentence on while the snapshot stays equal). Sorts by name.
     */
    record RowView(String name, StatusLine line, double progress, boolean direct) {}

    /**
     * Each column's order over the rows themselves, from the snapshot, for the table's sort; a
     * column without one does not sort. Filled as the columns are built.
     */
    private final Map<TableColumn<TorrentRow, ?>, java.util.Comparator<TorrentRow>> rowComparators =
            new java.util.HashMap<>();

    /** The sort order's columns' comparators chained, each reversed where its header says; null unsorted. */
    private java.util.@Nullable Comparator<TorrentRow> rowComparator(TableView<TorrentRow> table) {
        java.util.Comparator<TorrentRow> out = null;
        for (TableColumn<TorrentRow, ?> column : table.getSortOrder()) {
            java.util.Comparator<TorrentRow> c = rowComparators.get(column);
            if (c == null) continue;
            if (column.getSortType() == TableColumn.SortType.DESCENDING) c = c.reversed();
            out = out == null ? c : out.thenComparing(c);
        }
        return out;
    }

    private TableColumn<TorrentRow, RowView> nameColumn() {
        TableColumn<TorrentRow, RowView> column = new TableColumn<>(tr("common.name"));
        column.setId("name");
        rowComparators.put(
                column, java.util.Comparator.comparing(row -> row.torrent().name(), String.CASE_INSENSITIVE_ORDER));
        column.setPrefWidth(360);
        column.setCellValueFactory(cell -> {
            TorrentRow row = cell.getValue();
            return row.torrentProperty()
                    .map(t -> new RowView(
                            t.name(),
                            StatusLine.of(t, row.quietSeconds(), shareLimitFor(t), settings.filesToPick(t.id())),
                            t.progress(),
                            t.direct()));
        });
        column.setComparator(java.util.Comparator.comparing(RowView::name, String.CASE_INSENSITIVE_ORDER));
        column.setCellFactory(c -> new NameCell());
        return column;
    }

    /**
     * Compact: the name. Comfortable: the state's glyph beside two lines, the name over a thin bar
     * and the status sentence; the bar and the glyph take the row's state colour from app.css.
     */
    private final class NameCell extends TableCell<TorrentRow, RowView> {
        private final Label glyph = new Label();
        private final Label name = new Label();
        private final javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar();
        private final Label lead = new Label();
        private final Label rest = new Label();
        private final HBox two;
        /** Before a download's name, in either density: it came from a link, not a torrent. */
        private final Icons.Glyph link = Icons.link().at(13);

        NameCell() {
            link.getStyleClass().add("row-link");
            Tooltip.install(link, Tooltips.of(tr("row.directTooltip")));
            name.setGraphicTextGap(6);
            glyph.getStyleClass().addAll("state-glyph", "row-glyph");
            name.getStyleClass().add("row-name");
            bar.getStyleClass().add("row-bar");
            lead.getStyleClass().add("state-lead");
            rest.getStyleClass().add("state-rest");
            lead.setMinWidth(Region.USE_PREF_SIZE);
            HBox sub = new HBox(lead, rest);
            sub.setAlignment(Pos.CENTER_LEFT);
            HBox under = new HBox(10, bar, sub);
            under.setAlignment(Pos.CENTER_LEFT);
            VBox lines = new VBox(3, name, under);
            lines.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(lines, Priority.ALWAYS);
            lines.setMinWidth(0);
            two = new HBox(8, glyph, lines);
            two.setAlignment(Pos.CENTER_LEFT);
            two.getStyleClass().add("row-two-lines");
        }

        @Override
        protected void updateItem(RowView item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
            } else if (density == Density.COMPACT) {
                name.setGraphic(null);
                setGraphic(item.direct() ? link : null);
                setGraphicTextGap(6);
                setText(item.name());
            } else {
                setText(null);
                glyph.setText(item.line().state().glyph());
                name.setText(item.name());
                name.setGraphic(item.direct() ? link : null);
                bar.setProgress(item.progress());
                lead.setText(item.line().lead());
                rest.setText(item.line().rest());
                setGraphic(two);
            }
        }
    }

    /**
     * A column whose cell value is a typed, comparable field of the row's current snapshot — so the
     * sort compares numbers, not their text — rendered through {@code text}. The value observes the
     * row's torrent property, so a new snapshot refreshes the cell in place.
     */
    private <T extends Comparable<? super T>> TableColumn<TorrentRow, T> column(
            String id,
            String title,
            double width,
            boolean visible,
            Function<Torrent, T> value,
            Function<T, String> text) {
        TableColumn<TorrentRow, T> column = new TableColumn<>(title);
        column.setId(id);
        rowComparators.put(column, java.util.Comparator.comparing((TorrentRow row) -> value.apply(row.torrent())));
        column.setPrefWidth(width);
        column.setVisible(visible);
        column.setCellValueFactory(cell -> cell.getValue().torrentProperty().map(value));
        column.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : text.apply(item));
            }
        });
        return column;
    }

    /** The share limit in force for a torrent: its own, else the global one. */
    private ShareLimit shareLimitFor(Torrent t) {
        return session.shareLimitFor(t);
    }

    /**
     * The Status column: the state's glyph, then the sentence, its lead in the state's colour. The
     * id stays {@code state}, so a remembered layout keeps its place and width for it. It sorts by
     * state, in {@link RowState}'s order: errors and stalls first.
     */
    private TableColumn<TorrentRow, StatusLine> statusColumn() {
        TableColumn<TorrentRow, StatusLine> column = new TableColumn<>(tr("column.state"));
        column.setId("state");
        // By state in RowState's order, then by name: the sentence is not built per compare.
        rowComparators.put(
                column,
                java.util.Comparator.comparing((TorrentRow row) -> RowState.of(row.torrent(), row.quietSeconds()))
                        .thenComparing(row -> row.torrent().name(), String.CASE_INSENSITIVE_ORDER));
        column.setPrefWidth(300);
        column.setCellValueFactory(cell -> {
            TorrentRow row = cell.getValue();
            return row.torrentProperty()
                    .map(t -> StatusLine.of(t, row.quietSeconds(), shareLimitFor(t), settings.filesToPick(t.id())));
        });
        column.setCellFactory(c -> new StatusCell());
        return column;
    }

    /** Glyph, lead and rest as three labels, coloured by the row's state pseudo-class in app.css. */
    private static final class StatusCell extends TableCell<TorrentRow, StatusLine> {
        private final Label glyph = new Label();
        private final Label lead = new Label();
        private final Label rest = new Label();
        private final HBox box = new HBox(glyph, lead, rest);

        StatusCell() {
            glyph.getStyleClass().add("state-glyph");
            lead.getStyleClass().add("state-lead");
            rest.getStyleClass().add("state-rest");
            glyph.setMinWidth(Region.USE_PREF_SIZE);
            lead.setMinWidth(Region.USE_PREF_SIZE);
            box.setAlignment(Pos.CENTER_LEFT);
            box.setSpacing(0);
            setText(null);
        }

        @Override
        protected void updateItem(StatusLine item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            glyph.setText(item.state().glyph());
            lead.setText(item.lead());
            rest.setText(item.rest());
            setAccessibleText(item.lead() + " " + item.rest());
            setGraphic(box);
        }
    }

    /**
     * A table row that carries its torrent's {@link RowState} as a pseudo-class ({@code st-seeding}
     * …) and {@code inactive} for the dimmed states, so app.css colours the glyph, the lead and the
     * progress bar from one place. It listens to the row's torrent, since an in-place update does
     * not call {@code updateItem}.
     */
    private static final class StateRow extends javafx.scene.control.TableRow<TorrentRow> {
        private static final javafx.css.PseudoClass INACTIVE = javafx.css.PseudoClass.getPseudoClass("inactive");
        // Invalidation, not change: two equal snapshots fire no change, yet the stall clock moved.
        private final javafx.beans.InvalidationListener onTorrent = o -> restyle();
        private @Nullable TorrentRow watched;
        private @Nullable RowState shown;

        @Override
        protected void updateItem(TorrentRow item, boolean empty) {
            super.updateItem(item, empty);
            if (watched != null) watched.torrentProperty().removeListener(onTorrent);
            watched = empty ? null : item;
            if (watched != null) watched.torrentProperty().addListener(onTorrent);
            restyle();
        }

        private void restyle() {
            RowState next = watched == null ? null : RowState.of(watched.torrent(), watched.quietSeconds());
            if (next == shown) return;
            if (shown != null)
                pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass(shown.pseudoClass()), false);
            if (next != null) pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass(next.pseudoClass()), true);
            pseudoClassStateChanged(INACTIVE, next != null && next.inactive());
            shown = next;
        }
    }

    /**
     * State colours on or off (Settings → General → Appearance): a style class on the scene root
     * that every state rule in app.css is scoped under. Off, rows keep their glyphs and sentences
     * in the ordinary text colour, and the bars in the accent.
     */
    private void applyStateColors() {
        var classes = host.getStyleClass();
        boolean on = settings.stateColors();
        if (on && !classes.contains("state-colors")) classes.add("state-colors");
        if (!on) classes.remove("state-colors");
    }

    /**
     * When the engine could not start: the reason, and the two ways out, under the welcome's drop
     * zone. Hidden otherwise; the palette offers both as commands as well.
     */
    @Initializer // from the constructor, through installWelcome
    private VBox buildEngineProblem() {
        engineProblemText = new Label();
        engineProblemText.getStyleClass().addAll("empty-hint", "engine-problem");
        engineProblemText.setWrapText(true);
        engineProblemText.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        engineProblemText.setMaxWidth(560);
        Button retry = new Button(tr("window.engine.retry"));
        retry.setFocusTraversable(false);
        retry.setOnAction(e -> startEngine(profile));
        Button other = new Button(tr("window.engine.switch"));
        other.setFocusTraversable(false);
        other.setOnAction(e -> chooseProfile());
        HBox ways = new HBox(8, retry, other);
        ways.setAlignment(Pos.CENTER);
        engineProblem = new VBox(10, engineProblemText, ways);
        engineProblem.setAlignment(Pos.CENTER);
        engineProblem.setVisible(false);
        engineProblem.setManaged(false);
        return engineProblem;
    }

    /**
     * The welcome over the table: the whole centre until the first torrent, and the table after it;
     * a filter that matches nothing shows the table's own placeholder instead. After the commands,
     * since its keys are theirs.
     */
    private void installWelcome() {
        welcome = buildWelcome();
        welcome.setProblem(buildEngineProblem());
        welcome.visibleProperty().bind(Bindings.isEmpty(rows.list()));
        welcome.managedProperty().bind(welcome.visibleProperty());
        welcome.visibleProperty().addListener((o, was, now) -> refreshWelcomeClipboard());
        // The welcome never sizes the split: its height would push the divider down (see
        // DetailSplit). The list appearing puts the saved position back.
        welcome.setMinHeight(0);
        welcome.setMinWidth(0); // and its width, with the pane beside the list
        welcome.visibleProperty().addListener((o, was, now) -> {
            if (!now && detailWanted && !split.getDividers().isEmpty())
                split.setDividerPositions(dividerFromSettings());
        });
        centre.getChildren().add(welcome);
        refreshWelcomeClipboard();
    }

    /** The welcome's four keys: the command, and what the welcome says it does. */
    private static final List<Map.Entry<String, String>> WELCOME_KEYS = List.of(
            Map.entry("file.open", "welcome.key.open"),
            Map.entry("file.addFromClipboard", "welcome.key.clipboard"),
            Map.entry("filter.focus", "welcome.key.omnibox"),
            Map.entry("app.settings", "welcome.key.settings"));

    private Welcome buildWelcome() {
        List<Welcome.Key> keys = new ArrayList<>();
        for (var k : WELCOME_KEYS) {
            Command c = command(k.getKey());
            keys.add(new Welcome.Key(c.hint(), tr(k.getValue()), c.run()));
        }
        Welcome w = new Welcome(
                keys, this::addFromClipboard, command("file.addFromClipboard").hint(), this::changeDownloadFolder);
        showDownloadFolder(w);
        return w;
    }

    /**
     * The welcome's footer: this machine's download folder with a "change", or, when the files are
     * not here, the daemon's folder as it names it (a path on its machine, changed in its own
     * Settings rows).
     */
    private void showDownloadFolder(Welcome w) {
        Engine e = engine;
        if (e != null && capabilities.lacks(Engine.Capability.LOCAL_FILES)) w.showRemoteFolder(e.downloadDir());
        else w.showFolder(folderText(settings.downloadDir()));
    }

    /** The welcome's clipboard card, read now: the clipboard has no change event, so on each look. */
    private void refreshWelcomeClipboard() {
        if (welcome == null || !welcome.isVisible()) return;
        welcome.showClipboard(clipboardCandidate().orElse(""));
    }

    /** The welcome footer's "change": the download folder, chosen and saved; the engine reads it live. */
    private void changeDownloadFolder() {
        FolderChooser.pick(
                stage,
                tr("settings.general.downloadDir"),
                settings.downloadDir().toString(),
                chosen -> {
                    settings.downloadDir(chosen.toPath());
                    settings.saveLater();
                    showDownloadFolder(welcome);
                });
    }

    private HBox buildStatusBar() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        // "3 errors", shown only while there are some; a click opens the log. Cleared with it.
        errorBadge.getStyleClass().add("error-badge");
        // The errors the status bar said since its history was last opened (MLOG-02, -06, -07): a
        // click opens that history, which marks them read.
        messages.setOnChange(() -> unreadErrors.set(messages.unreadErrors()));
        errorBadge
                .textProperty()
                .bind(Bindings.createStringBinding(() -> tr("status.errors", unreadErrors.get()), unreadErrors));
        errorBadge.visibleProperty().bind(unreadErrors.greaterThan(0));
        errorBadge.managedProperty().bind(errorBadge.visibleProperty());
        errorBadge.setAction(() -> command("view.messageLog").run().run());
        // "0.9.0 available", persistent where the status text is not; a click opens the download.
        updateBadge.getStyleClass().add("update-badge");
        updateBadge.setVisible(false);
        updateBadge.setManaged(false);
        updateBadge.setAction(() -> downloadUpdate());
        // "Sync ⚠" while the last sync failed; a click opens the Sync page. Cleared by a good one.
        syncBadge.getStyleClass().add("error-badge");
        syncBadge.setVisible(false);
        syncBadge.setManaged(false);
        syncBadge.setAction(() -> {
            settingsWindow().show(stage);
            settingsWindow().selectPageForCapture("Sync");
        });
        // The alternative-speed toggle: a click flips the manual switch; the schedule shows too.
        altSpeedToggle.getStyleClass().add("alt-speed");
        altSpeedToggle.setText(tr("status.altSpeed", com.torrenta.session.SpeedMode.Reason.NONE.pill()));
        altSpeedToggle.setAction(() -> toggleAlternativeSpeed());
        // A switch to a screen reader, on while the alternative limits are (ACC-02).
        altSpeedToggle.setToggle(
                () -> altSpeedToggle.getPseudoClassStates().contains(javafx.css.PseudoClass.getPseudoClass("active")));
        // The status text is the door to its own history: a click shows what scrolled past.
        status.getStyleClass().add("status-message");
        status.setAction(() -> messagePopup.toggle());
        // The rates lead the right-hand group, as the redesign has them: each with its minute.
        downRate.getStyleClass().add("status-rate-down");
        upRate.getStyleClass().add("status-rate-up");
        // The session starts idle, so the minute before it began is drawn as the zero it was.
        downSpark.setZeroBefore(true);
        upSpark.setZeroBefore(true);
        HBox down = new HBox(6, downRate, downSpark);
        HBox up = new HBox(6, upRate, upSpark);
        down.setAlignment(Pos.CENTER_LEFT);
        up.setAlignment(Pos.CENTER_LEFT);
        down.getStyleClass().add("status-rate");
        up.getStyleClass().add("status-rate");
        // The port and the DHT lead, quiet until the engine says something; a click opens the
        // Settings page that changes them. Free space follows the alternative-speed switch; a click
        // opens the folder.
        portDot.getStyleClass().add("port-dot");
        portStatus.setGraphic(portDot);
        portStatus.getStyleClass().add("network-status");
        portStatus.setTooltip(portTip);
        portStatus.setAction(() -> openSettingsPage("CONNECTION"));
        dhtStatus.getStyleClass().add("network-status");
        dhtStatus.setTooltip(Tooltips.of(tr("status.dht.tip")));
        dhtStatus.setAction(() -> openSettingsPage("PROTOCOL"));
        freeStatus.getStyleClass().add("network-status");
        freeStatus.setTooltip(freeTip);
        freeStatus.setAction(() -> opener.accept(settings.downloadDir().toUri().toString()));
        for (Label l : List.of(portStatus, dhtStatus, freeStatus)) reveal(l, false);
        // The leak check's shield: only while something is bound; a click opens its card.
        leakPill.getStyleClass().add("leak-pill");
        leakPill.setGraphic(Icons.shield().at(14));
        leakPill.setAction(() -> leakCard.toggle());
        reveal(leakPill, false);
        // The message is the one that gives way: the rates, the switch and the counts keep their width.
        status.setMinWidth(0);
        status.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(status, Priority.SOMETIMES);
        // Undo, after the message that said what was done; for ten seconds, then Shortcut+Z alone.
        undoOffer.setText(undoOfferText());
        undoOffer.getStyleClass().add("status-undo");
        undoOffer.setMinWidth(Region.USE_PREF_SIZE);
        undoOffer.managedProperty().bind(undoOffer.visibleProperty());
        undoOffer.setVisible(false);
        undoOffer.setAction(() -> undoNewest());
        undoOfferTimeout.setOnFinished(e -> undoOffer.setVisible(false));
        // The echo area at the left (WIN-01, WIN-16): the message and its Undo; the network's
        // entries open the right-hand group.
        HBox bar = new HBox(
                12,
                status,
                undoOffer,
                spacer,
                portStatus,
                leakPill,
                dhtStatus,
                down,
                up,
                altSpeedToggle,
                freeStatus,
                updateBadge,
                syncBadge,
                errorBadge);
        bar.setAlignment(Pos.CENTER_LEFT);
        for (Region r : List.<Region>of(
                portStatus,
                leakPill,
                dhtStatus,
                down,
                up,
                altSpeedToggle,
                freeStatus,
                updateBadge,
                syncBadge,
                errorBadge)) r.setMinWidth(Region.USE_PREF_SIZE);
        bar.setPadding(new Insets(4, 10, 4, 10));
        bar.getStyleClass().add("status-bar");
        return bar;
    }

    private void openSettingsPage(String page) {
        settingsWindow().show(stage);
        settingsWindow().selectPageForCapture(page);
    }

    /** FX thread: the network entries as the poll found them; an absent one is hidden. */
    private void showNetwork(
            Optional<NetworkStatus.Port> port, Optional<String> dht, Optional<NetworkStatus.Free> space) {
        boolean chrome = SimpleMode.chrome(simpleOn.get());
        reveal(portStatus, chrome && port.isPresent());
        port.ifPresent(p -> {
            portStatus.setText(p.text());
            portTip.setText(p.tooltip());
            var classes = portDot.getStyleClass();
            for (NetworkStatus.Dot d : NetworkStatus.Dot.values()) if (d != p.dot()) classes.remove(d.styleClass);
            if (!classes.contains(p.dot().styleClass)) classes.add(p.dot().styleClass);
        });
        reveal(dhtStatus, chrome && dht.isPresent());
        dht.ifPresent(dhtStatus::setText);
        reveal(freeStatus, space.isPresent());
        space.ifPresent(f -> {
            freeStatus.setText(f.text());
            freeTip.setText(f.tooltip());
            if (f.low() != freeStatus.getStyleClass().contains("free-low")) {
                if (f.low()) freeStatus.getStyleClass().add("free-low");
                else freeStatus.getStyleClass().remove("free-low");
            }
        });
    }

    private static void reveal(javafx.scene.Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /**
     * Poll thread: the free space where downloads go, read every five seconds (a file-store
     * query, cheap but not free) and kept in between.
     */
    private Optional<NetworkStatus.Free> freeSpace(long nowSeconds) {
        // A daemon's files are on its machine: this one's disk says nothing about them.
        if (capabilities.lacks(Engine.Capability.LOCAL_FILES)) {
            freeCheckedAt = 0;
            return Optional.empty();
        }
        if (freeCheckedAt > 0 && nowSeconds - freeCheckedAt < 5) return free;
        boolean first = freeCheckedAt == 0;
        freeCheckedAt = nowSeconds;
        Path dir = settings.downloadDir();
        // The first look at once, so the bar has it from the first frame; the others on a
        // virtual thread, since a file-store query can block on a network mount and a tick that
        // waits delays every listener and the window's frame with it.
        if (first) {
            free = readFree(dir);
        } else if (!freeReading) {
            freeReading = true;
            Thread.ofVirtual().name("free-space").start(() -> {
                try {
                    free = readFree(dir);
                } finally {
                    freeReading = false;
                }
            });
        }
        return free;
    }

    private static Optional<NetworkStatus.Free> readFree(Path dir) {
        return FreeSpace.disk(dir).map(d -> NetworkStatus.free(d, folderText(dir)));
    }

    /**
     * Poll thread: the leak check (roadmap 1.1, item 8). With the exit check on, its two requests
     * are asked again every ten minutes, at once when the binding or the swarm's view of this
     * machine moved, and when Check now was pressed, on a worker of their own; the verdict is
     * decided every poll from the last answers. {@code connection.pauseWhenExposed} acts on it
     * ({@link ExposurePause}). Nothing for an unbound session, or a daemon's.
     */
    private Optional<LeakView> checkLeaks(
            Engine engine, InterfaceWatch.State binding, String swarmSees, List<Torrent> torrents, long nowSeconds) {
        if (capabilities.lacks(Engine.Capability.LISTEN_DETAILS)) return Optional.empty();
        boolean on = settings.exitCheck();
        if (on && binding.presence() == InterfaceWatch.Presence.UP && !exitChecking) {
            String askedFor = binding + "|" + swarmSees;
            boolean moved = exitCheckWanted || !askedFor.equals(exitAskedFor);
            if (ExitCheck.due(exits, nowSeconds, moved)) {
                exitAskedFor = askedFor;
                exitCheckWanted = false;
                exitChecking = true;
                String url = settings.exitCheckUrl().isEmpty() ? ExitCheck.DEFAULT_URL : settings.exitCheckUrl();
                java.util.Optional<java.net.InetAddress> local = ExitCheck.localAddress(binding);
                Thread.ofVirtual().name("exit-check").start(() -> {
                    try {
                        exits = ExitCheck.ask(url, local, nowSeconds);
                    } finally {
                        exitChecking = false;
                    }
                });
            }
        }
        if (!on) exitCheckWanted = false;
        ExitCheck.Exits known = on ? exits : ExitCheck.Exits.NONE;
        LeakCheck.Verdict verdict = LeakCheck.verdict(binding, swarmSees, known.bound(), known.around());
        holdWhileExposed(engine, verdict, on && settings.pauseWhenExposed(), torrents);
        if (verdict == LeakCheck.Verdict.UNBOUND) return Optional.empty();
        return Optional.of(LeakView.of(verdict, binding, swarmSees, known, on));
    }

    /** Poll thread: one {@link ExposurePause} step, said in the log when it paused or resumed. */
    private void holdWhileExposed(Engine engine, LeakCheck.Verdict verdict, boolean enabled, List<Torrent> torrents) {
        ExposurePause.Step step = ExposurePause.next(verdict, enabled, torrents, exposureHeld);
        exposureHeld = step.held();
        if (step.nothing()) return;
        for (String id : step.pause()) {
            try {
                engine.pause(id);
            } catch (EngineException e) {
                LOG.log(Level.FINE, "Not paused while exposed: " + id, e);
            }
        }
        for (String id : step.resume()) {
            try {
                engine.resume(id);
            } catch (EngineException e) {
                LOG.log(Level.FINE, "Not resumed once protected: " + id, e);
            }
        }
        String text = step.pause().isEmpty()
                ? tr("leak.resumed", step.resume().size())
                : tr("leak.paused", step.pause().size());
        EngineEvent.Level level = step.pause().isEmpty() ? EngineEvent.Level.INFO : EngineEvent.Level.WARNING;
        Platform.runLater(() -> {
            log.add(EngineEvent.session(level, text));
            setStatus(text, level);
        });
    }

    /** FX thread: the shield and its card as the poll decided them; none hides the pill. */
    private void showLeak(Optional<LeakView> leak, boolean checking) {
        reveal(leakPill, leak.isPresent());
        if (leak.isEmpty()) {
            leakCard.hide();
            return;
        }
        LeakView view = leak.get();
        leakPill.setText(view.pill());
        leakPill.getStyleClass().removeIf(c -> c.startsWith("leak-") && !c.equals("leak-pill"));
        leakPill.getStyleClass().add(view.styleClass());
        leakCard.update(view, checking);
    }

    /** Poll thread: the bound interface as last read; null before the first look. */
    private InterfaceWatch.@Nullable State bound;

    private long boundCheckedAt;

    /** The interfaces as last enumerated on a virtual thread; the ones the poll last used. */
    private volatile @Nullable List<InterfaceWatch.Nic> nicsRead;

    private @Nullable List<InterfaceWatch.Nic> nicsUsed;
    private volatile boolean nicsReading;

    /**
     * Poll thread: the interface the settings bind to, read every five seconds ({@link
     * InterfaceWatch}). A binding that stops reaching anyone, or comes back, is said in the log
     * and the status bar; the same binding coming up, going down or changing its addresses binds
     * the engine again, since libtorrent does not notice an interface that returns. A daemon's
     * network is not this machine's, so it is never looked at for one.
     */
    private InterfaceWatch.State watchInterface(Engine engine, long nowSeconds) {
        if (capabilities.lacks(Engine.Capability.LISTEN_DETAILS)) return InterfaceWatch.State.UNBOUND;
        if (bound != null && nowSeconds - boundCheckedAt < 5) return bound;
        boundCheckedAt = nowSeconds;
        InterfaceWatch.State before = bound;
        // Enumerating the interfaces takes 50-500 ms on Windows and on hosts with many virtual
        // ones: at once for the first look, then on a virtual thread, the poll using the last
        // list read (one period behind) and skipping the look while nothing new came.
        List<InterfaceWatch.Nic> nics;
        if (before == null) {
            nics = InterfaceWatch.system();
        } else {
            if (!nicsReading) {
                nicsReading = true;
                Thread.ofVirtual().name("interface-watch").start(() -> {
                    try {
                        nicsRead = InterfaceWatch.system();
                    } finally {
                        nicsReading = false;
                    }
                });
            }
            nics = nicsRead;
            if (nics == null || nics == nicsUsed) return before;
        }
        nicsUsed = nics;
        InterfaceWatch.State now = InterfaceWatch.of(settings.get(Settings.CONN_INTERFACE, ""), nics);
        bound = now;
        InterfaceWatch.change(before, now)
                .ifPresent(change -> Platform.runLater(() -> {
                    EngineEvent.Level level = change.warning() ? EngineEvent.Level.WARNING : EngineEvent.Level.INFO;
                    log.add(EngineEvent.session(level, change.text()));
                    setStatus(change.text(), level);
                }));
        if (before != null && before.bound().equals(now.bound()) && !before.equals(now)) {
            try {
                engine.rebind();
            } catch (EngineException e) {
                LOG.log(Level.FINE, "Rebinding after an interface change failed", e);
            }
        }
        return now;
    }

    /**
     * A folder as the welcome and the status bar write it: {@code ~} under home, on every OS alike
     * (OS-04), as the config folder is {@code ~/.torrenta} on all three.
     */
    private static String folderText(Path dir) {
        String home = System.getProperty("user.home");
        return WelcomeText.folder(dir, home == null ? null : Path.of(home), true);
    }

    /** FX thread. The session's rates and their last minute, from the history the poll fills. */
    private void showRates(Engine.Rates r, long nowSeconds) {
        downRate.setText(tr("status.rateDown", Bytes.rate(r.download())));
        upRate.setText(tr("status.rateUp", Bytes.rate(r.upload())));
        List<SpeedHistory.Sample> minute = session.history().samples(60, nowSeconds);
        downSpark.show(minute, 60, nowSeconds);
        upSpark.show(minute, 60, nowSeconds);
    }

    /** The status bar's right-hand group as words, for the capture hook. */
    private String statusBarForCapture() {
        List<String> parts = new ArrayList<>(List.of(downRate.getText(), upRate.getText(), altSpeedToggle.getText()));
        if (freeStatus.isVisible()) parts.add(freeStatus.getText());
        if (errorBadge.isVisible()) parts.add(errorBadge.getText());
        return String.join(" | ", parts);
    }

    /**
     * FX thread. A file of the torrent shown, served while it downloads: handed to the player
     * ({@code stream.player}, else mpv or VLC wherever they are), or its URL put on the clipboard.
     * The URL and the player are found off the FX thread: the first starts a server, the second
     * may ask the registry.
     */
    private void streamFile(FileRows.Row row, boolean play) {
        String id = detailId;
        if (id == null) return;
        String name = row.name();
        String chosen = settings.get(Settings.STREAM_PLAYER, "");
        Thread.ofVirtual().name("stream").start(() -> {
            String url;
            try {
                url = session.streamUrl(id, row.index(), name);
            } catch (java.io.IOException e) {
                Platform.runLater(
                        () -> setStatus(Objects.toString(e.getMessage(), e.toString()), EngineEvent.Level.WARNING));
                return;
            }
            if (!play) {
                Platform.runLater(() -> {
                    javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
                    content.putString(url);
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
                    say("status.streamCopied", name);
                });
                return;
            }
            Optional<Path> player = com.torrenta.stream.Player.forThisMachine(chosen);
            if (player.isEmpty()) {
                Platform.runLater(() -> say("status.player.cannotFind"));
                return;
            }
            try {
                com.torrenta.stream.Player.launch(player.get(), url);
                String which = com.torrenta.stream.Player.nameOf(player.get());
                Platform.runLater(() -> say("status.streaming", name, which));
            } catch (java.io.IOException e) {
                Platform.runLater(() -> say("status.playerFailed", e.getMessage()));
            }
        });
    }

    /**
     * The status bar says catalogue message {@code key}, its severity read off the key (MLOG-05):
     * {@code status.*Failed} red, {@code status.*Cannot…} amber, anything else plain.
     */
    private void say(String key, @Nullable Object... args) {
        setStatus(tr(key, args), StatusSeverity.ofKey(key));
    }

    private void setStatus(String text) {
        setStatus(text, EngineEvent.Level.INFO);
    }

    /**
     * The status bar says {@code text}, coloured by {@code level}, and the message log keeps it.
     * One line replaces the next, so an error that lands while nobody is looking is still in the
     * log, in red, when the status bar is clicked.
     */
    private void setStatus(String text, EngineEvent.Level level) {
        status.setText(text);
        status.getStyleClass().removeAll("status-warning", "status-error");
        if (level == EngineEvent.Level.ERROR) status.getStyleClass().add("status-error");
        else if (level == EngineEvent.Level.WARNING) status.getStyleClass().add("status-warning");
        messages.add(text, level, java.time.Instant.now());
    }

    /** The debug log's window, built the first time it is asked for. */
    private void showDebugLog() {
        debugLogWindow().show();
    }

    /** The Debug Log's window, built the first time something asks for it (PERF-14). */
    private DebugLogWindow debugLogWindow() {
        DebugLogWindow built = debugLogWindow;
        if (built == null) {
            built = new DebugLogWindow(stage, this::showReportProblem);
            debugLogWindow = built;
        }
        return built;
    }

    /**
     * Help → Report a Problem: the two session logs and the system details, redacted on a worker,
     * shown for reading before anything goes to GitHub. The list's names are taken here, on the FX
     * thread, so the worker can replace them without touching the rows.
     */
    private void showReportProblem() {
        reportNames = rows.list().stream().map(r -> r.torrent().name()).toList();
        reportEngine = profile.isLocal() ? "libtorrent (local)" : "Transmission (remote)";
        if (reportWindow == null) {
            reportWindow = new ReportProblemWindow(
                    stage,
                    () -> ProblemReport.assemble(
                            DebugLog.fileIn(configDir),
                            DebugLog.previousIn(configDir),
                            reportEngine,
                            settings.entries(),
                            DebugLog.text(),
                            Redactor.forThisMachine(reportNames)),
                    opener);
        }
        reportWindow.show();
    }
}
