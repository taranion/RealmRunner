package org.prelle.mudclient.jfx;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.io.PipedWriter;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.prelle.ansi.AParsedElement;
import org.prelle.ansi.commands.DeviceAttributes;
import org.prelle.ansi.commands.DeviceAttributes.Variant;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.SessionProtocol;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.SoundManager;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.introspector.Property;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;

import com.graphicmud.Localization;
import com.graphicmud.symbol.DefaultSymbolManager;
import com.graphicmud.symbol.SymbolManager;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 *
 */
public class MUDClientMain extends Application {

	private final static Logger logger = System.getLogger("MUDClientMain");

	static record HistoryEntry(String text, Node node) {
	}

	private MainConfig mainConfig;

	private SymbolManager symbols;

	private WelcomePane welcome;
	private TabPane tabs;
	
	private List<HistoryEntry> history;
	private Session session;
	private Map<MUDSession, Tab> sessionTabs;
	
	private static final BooleanProperty darkMode = new SimpleBooleanProperty(false);

	public static BooleanProperty darkModeProperty() {
		return darkMode;
	}

	public static boolean isDarkMode() {
		return darkMode.get();
	}

	private BooleanProperty musicEnabled = new SimpleBooleanProperty(true);
	private BooleanProperty soundEnabled = new SimpleBooleanProperty(true);
	private SwitchIconButton btnTheme, btnMusic, btnSound;
	
	private SoundManager soundManager;

	//-------------------------------------------------------------------
	/**
	 * @param args
	 */
	public static void main(String[] args) {
		Application.launch(args);

	}

	//-------------------------------------------------------------------
	/**
	 * @see javafx.application.Application#init()
	 */
	@Override
	public void init() {
		history = new ArrayList<MUDClientMain.HistoryEntry>();
		sessionTabs = new LinkedHashMap<>();
		symbols = new DefaultSymbolManager(
				Paths.get("/home/prelle/git/MUD2024/Example MUD","src/main/resources/static/symbols"),
				new com.graphicmud.symbol.jfx.JavaFXTileGraphicLoader());
		try {
			readConfig();
			DataFileManager.configure(mainConfig);
			soundManager = new JavaFXSoundManager();
			
			Localization.addPropertiesFrom("Localization");
		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		btnMusic = new SwitchIconButton(musicEnabled, "musical-note.png", "no-music.png", "Toggle game music");
		btnSound = new SwitchIconButton(soundEnabled, "sound-waves.png", "no-sound.png", "Toggle game sounds");
		btnTheme = new SwitchIconButton(darkMode, "day-mode.png", "night-mode2.png", "Toggle light/dark theme");
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		darkMode.addListener( (_, _, newVal) -> {
			if (newVal) {
				Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());
			} else {
				Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());
			}
		});
		
		btnTheme.setOnAction( (_) -> {
			darkMode.set(!darkMode.get());
		});
		btnMusic.setOnAction( (_) -> {
			musicEnabled.set(!musicEnabled.get());
		});
		btnSound.setOnAction( (_) -> {
			soundEnabled.set(!soundEnabled.get());
		});
	}

	//-------------------------------------------------------------------
	/**
	 * @see javafx.application.Application#start(javafx.stage.Stage)
	 */
	@Override
	public void start(Stage stage) throws Exception {
        // find more themes in 'atlantafx.base.theme' package
        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());
        //Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());
		tabs = new TabPane();
		// Add welcome pane
		welcome = new WelcomePane( (name,cfg) -> connectWith(name,cfg, stage));
		var mainTab = new Tab("New", welcome);
		mainTab.setClosable(false);
		tabs.getTabs().add(mainTab);
		
		welcome.setData(mainConfig);
		
		var button = new Button("My button");
		initComponents();
		initInteractivity();
        HeaderBar.setAlignment(button, Pos.CENTER_LEFT);
        HeaderBar.setMargin(button, new Insets(5));
        var headerBar = new HeaderBar();
        headerBar.setLeft(new Label("RealmRunner"));
        headerBar.setCenter(button);
        headerBar.setRight(new HBox(0,btnSound,btnMusic,btnTheme));

        var root = new BorderPane();
        root.setStyle("-fx-background: #afafbf;");
        root.setTop(headerBar);
        root.setCenter(tabs);


		Scene scene = new Scene(root, 1000,1200);
		var customCss = MUDClientMain.class.getResource("/org/prelle/mudclient/jfx/realmrunner.css");
		if (customCss != null) {
			scene.getStylesheets().add(customCss.toExternalForm());
		}
		stage.setScene(scene);
		stage.setWidth(1500);
       
        stage.initStyle(StageStyle.EXTENDED);
		stage.show();
		
		Platform.accessibilityActiveProperty().addListener( (_,_,n ) -> {
			logger.log(Level.INFO, "Accessibility is now {0}", n?"active":"inactive");
		});
	}

	//-------------------------------------------------------------------
	public void readConfig() throws FileNotFoundException {
		DumperOptions options = new DumperOptions();
        options.setIndent(2);
        options.setPrettyFlow(true);
        // Fix below - additional configuration
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);

		Representer representer = new Representer(options) {
		    @Override
		    protected NodeTuple representJavaBeanProperty(Object javaBean, Property property, Object propertyValue,Tag customTag) {
		        // if value of property is null, ignore it.
		        if (propertyValue == null) {
		            return null;
		        }
		        else {
		            return super.representJavaBeanProperty(javaBean, property, propertyValue, customTag);
		        }
		    }
		};
		representer.addClassTag(MainConfig.class, Tag.MAP);



		Yaml yaml = new Yaml(representer);
		String homeDir  = System.getProperty("user.home", "/tmp");
		Path configDir  = Paths.get(homeDir, ".realmrunner");
		Path configFile = configDir.resolve("config.yml");
		MainConfig.CONFIG_DIR=configDir;
		System.out.println("Try to read config from "+configFile.toAbsolutePath());
		try {
			mainConfig = (Files.exists(configFile))?yaml.loadAs(new FileReader(configFile.toFile()), MainConfig.class):(new MainConfig());
		} catch (FileNotFoundException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		System.out.println("Main config = "+mainConfig);
	}

	//-------------------------------------------------------------------
	private static URI getTargetURI(Config cfg) {
		if (cfg.getProtocol()==SessionProtocol.WEBSOCKET && cfg.getUrl()!=null) {
			return cfg.getUrl();
		}
		return URI.create("telnet://"+cfg.getServer()+":"+cfg.getPort());
	}

	//-------------------------------------------------------------------
	private void connectWith(String name, Config connectWith, Stage stage) {
		logger.log(Level.INFO, "Connect with {0}", connectWith);
		
		MUDSessionUserInterfaceJFX ui = new MUDSessionUserInterfaceJFX();
		
		// Start a new MUDSession
		try {
			MUDSession session = MUDSession.builder()
					.withWorld(name)
					.withTarget(getTargetURI(connectWith))
					.withUserInterface(ui)
//					.setClientConfig(connectWith)
//					.setTerminalTypes("Realm Runner","xterm","MTTS 271")
					.build();
			if (session!=null) {
				Tab tab = new Tab(connectWith.getServer(), ui);
				tab.setOnClosed(_ -> {
					logger.log(Level.INFO, "User is closing tab for session {0}", session);
					session.close();
					sessionTabs.remove(session);
				});
				tabs.getTabs().add(tab);
				tabs.getSelectionModel().select(tab);
				sessionTabs.put(session, tab);
				
				logger.log(Level.INFO, session.getPipeline().toString());
				session.setSessionListener(sess -> {
					logger.log(Level.INFO, "Session {0} changed (Fx={1})", sess.getWorld(), Platform.isFxApplicationThread());
					if (sess.isClosed()) {
						Platform.runLater( () -> {
							Tab t = sessionTabs.get(sess);
							if (t!=null) {
								tabs.getTabs().remove(t);
								t.setClosable(true);
								t.setDisable(true);
								sessionTabs.remove(sess);
							}
						});
					}
				});
				session.start();
			}
		} catch (UnknownHostException e) {
			    var alert = new Alert(AlertType.ERROR);
			    alert.setTitle("Error Dialog");
			    alert.setHeaderText("Unknown host");
			    alert.setContentText("The specified host could not be resolved: "+connectWith.getServer());
			    alert.initOwner(stage.getOwner());
			    alert.show();

		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
	}

}
