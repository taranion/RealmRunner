package org.prelle.realmrunner.network;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.Constructor;
import org.yaml.snakeyaml.introspector.Property;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;

/**
 * Shared configuration persistence for RealmRunner clients (JFX and CLI).
 */
public final class ConfigStorage {

	private static final Logger logger = System.getLogger("mud.client.config");

	public static final String CONFIG_DIR_NAME = ".realmrunner";
	public static final String CONFIG_FILE_NAME = "config.yml";

	private ConfigStorage() {
	}

	//-------------------------------------------------------------------
	public static Path getDefaultConfigDir() {
		String homeDir = System.getProperty("user.home", "/tmp");
		return Paths.get(homeDir, CONFIG_DIR_NAME);
	}

	//-------------------------------------------------------------------
	public static Yaml createYaml() {
		DumperOptions options = new DumperOptions();
		options.setIndent(2);
		options.setPrettyFlow(true);
		options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);

		Representer representer = new Representer(options) {
			{
				this.representers.put(URI.class, data -> representScalar(Tag.STR, data.toString()));
			}

			@Override
			protected NodeTuple representJavaBeanProperty(Object javaBean, Property property, Object propertyValue, Tag customTag) {
				if (propertyValue == null) {
					return null;
				}
				return super.representJavaBeanProperty(javaBean, property, propertyValue, customTag);
			}
		};
		representer.addClassTag(MainConfig.class, Tag.MAP);

		Constructor constructor = new Constructor(MainConfig.class, new LoaderOptions()) {
			@Override
			protected Object constructObjectNoCheck(Node node) {
				if (node.getType() == URI.class) {
					if (node instanceof ScalarNode scalar) {
						String value = scalar.getValue();
						return (value == null || value.isBlank()) ? null : URI.create(value.trim());
					}
					if (node instanceof MappingNode mapping && mapping.getValue().isEmpty()) {
						return null;
					}
				}
				return super.constructObjectNoCheck(node);
			}
		};

		return new Yaml(constructor, representer, options);
	}

	//-------------------------------------------------------------------
	public static MainConfig loadMainConfig(Path configDir) {
		MainConfig.CONFIG_DIR = configDir;
		Path configFile = configDir.resolve(CONFIG_FILE_NAME);
		if (!Files.exists(configFile)) {
			return new MainConfig();
		}
		try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
			MainConfig loaded = createYaml().loadAs(reader, MainConfig.class);
			return (loaded != null) ? loaded : new MainConfig();
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed reading config from {0}: {1}", configFile, e.getMessage());
			return new MainConfig();
		}
	}

	//-------------------------------------------------------------------
	public static void saveMainConfig(Path configDir, MainConfig mainConfig) {
		if (mainConfig == null || configDir == null) {
			return;
		}
		Path configFile = configDir.resolve(CONFIG_FILE_NAME);
		Path tmp = configDir.resolve(CONFIG_FILE_NAME + ".tmp");
		try {
			Files.createDirectories(configDir);
			try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				createYaml().dump(mainConfig, out);
			}
			try {
				Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING);
			}
			logger.log(Level.INFO, "Saved config to {0}", configFile.toAbsolutePath());
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed saving config to {0}: {1}", configFile, e.getMessage());
		}
	}

	//-------------------------------------------------------------------
	public static URI resolveTargetURI(Config cfg) {
		if (cfg.getUrl() != null) {
			return cfg.getUrl();
		}
		String scheme = (cfg.getProtocol() == SessionProtocol.WEBSOCKET) ? "ws" : "telnet";
		int port = cfg.getPort() > 0 ? cfg.getPort() : (cfg.getProtocol() == SessionProtocol.WEBSOCKET ? 80 : 23);
		return URI.create(scheme + "://" + cfg.getServer() + ":" + port);
	}
}
