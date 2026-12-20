package org.prelle.realmrunner.gmcp;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.GMCPHandler;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mud4j.gmcp.GMCPPackage;
import org.prelle.mud4j.gmcp.GenericGMCPCommand;
import org.prelle.mud4j.gmcp.Char.CharEquipment;
import org.prelle.mud4j.gmcp.Char.CharInventory;
import org.prelle.mud4j.gmcp.Char.CharPackage;
import org.prelle.mud4j.gmcp.Char.CharQuests;
import org.prelle.mud4j.gmcp.Char.MaxStats;
import org.prelle.mud4j.gmcp.Char.Stats;
import org.prelle.mud4j.gmcp.CharItems.CharItemsAdd;
import org.prelle.mud4j.gmcp.CharItems.CharItemsList;
import org.prelle.mud4j.gmcp.CharItems.CharItemsPackage;
import org.prelle.mud4j.gmcp.CharItems.CharItemsPackage.LocationType;
import org.prelle.mud4j.gmcp.CharItems.CharItemsRemove;
import org.prelle.mud4j.gmcp.CharItems.CharItemsUpdate;
import org.prelle.mud4j.gmcp.CharLogin.CharLoginPackage;
import org.prelle.mud4j.gmcp.CharSkills.CharSkillsPackage;
import org.prelle.mud4j.gmcp.Client.ClientPackage;
import org.prelle.mud4j.gmcp.ClientMedia.ClientMediaPackage;
import org.prelle.mud4j.gmcp.ClientMedia.ClientMediaPlay;
import org.prelle.mud4j.gmcp.ClientMedia.ClientMediaStop;
import org.prelle.mud4j.gmcp.Comm.AardwolfChannel;
import org.prelle.mud4j.gmcp.Comm.ChannelDefinitions;
import org.prelle.mud4j.gmcp.Comm.CommChannelText;
import org.prelle.mud4j.gmcp.Comm.CommPackage;
import org.prelle.mud4j.gmcp.Core.CorePackage;
import org.prelle.mud4j.gmcp.Room.Player;
import org.prelle.mud4j.gmcp.Room.RoomContents;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.Room.RoomItemsPackage;
import org.prelle.mud4j.gmcp.Room.RoomMobiles;
import org.prelle.mud4j.gmcp.Room.RoomPackage;
import org.prelle.mud4j.gmcp.Room.RoomPlayers;
import org.prelle.mud4j.gmcp.beip.BeipTilemapPackage;
import org.prelle.mud4j.gmcp.ire.IRETasksPackage;
import org.prelle.mud4j.gmcp.ire.Task;
import org.prelle.mud4j.gmcp.ire.TasksCompleted;
import org.prelle.mud4j.gmcp.ire.TasksList;
import org.prelle.mud4j.gmcp.ire.TasksRequest;
import org.prelle.mud4j.gmcp.ire.TasksUpdate;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapEntity;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapPackage;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapUpdate;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapView;
import org.prelle.mud4j.gmcp.mudstandards.TransmittedEntity;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharPackage;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharQuests;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharSkillsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharSkillsValues;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharStatsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharStatsValues;
import org.prelle.mud4j.gmcp.mudstandards.character.TransmittedQuest;
import org.prelle.mud4j.gmcp.mudstandards.dialog.MUDStdDialogPackage;
import org.prelle.mud4j.gmcp.mudstandards.frame.MudStdFramePackage;
import org.prelle.mud4j.gmcp.mudstandards.resources.MudStdResourcesPackage;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourceDef;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesDefinition;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesRequest;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesUpdate;
import org.prelle.mud4j.gmcp.mudstandards.resources.UpdatedResource;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mud4j.gmcp.mudstandards.room.MudStdRoomPackage;
import org.prelle.mud4j.gmcp.nukefire.NukeFireMapPackage;
import org.prelle.mud4j.gmcp.terminal.TerminalPackage;
import org.prelle.mud4j.gmcp.tilemap.TilemapPackage;
import org.prelle.mud4j.gmcp.webview.WebviewPackage;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;
import org.prelle.mudevents.ResourceDefinitionEvent;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.game.ChannelDefinition;
import org.prelle.mudevents.game.ChannelDefinitionsEvent;
import org.prelle.mudevents.game.ChannelMessageEvent;
import org.prelle.mudevents.game.EntityAction;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListAddEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListRemoveEvent;
import org.prelle.mudevents.game.EntityListScope;
import org.prelle.mudevents.game.Quest;
import org.prelle.mudevents.game.QuestListEvent;
import org.prelle.mudevents.game.QuestObjective;
import org.prelle.mudevents.game.QuestState;
import org.prelle.mudevents.game.QuestType;
import org.prelle.mudevents.telnet.MUDEventsTelnetEventFactory;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.media.MediaType;
import org.prelle.realmrunner.media.PlayMediaEvent;
import org.prelle.realmrunner.media.StopMediaEvent;
import org.prelle.telnet.event.TelnetSubnegotiationEvent;

/**
 * Event processor and bidirectional mapper for GMCP commands in a {@link MUDEventPipeline}.
 * <p>
 * Responsibilities:
 * <ul>
 *   <li>Inbound (remote -&gt; client): Converts incoming GMCP commands into typed domain events
 *       (e.g. {@link ResourceDefinitionEvent}, {@link ResourceUpdateEvent}) and dispatches to registered GMCP listeners.</li>
 *   <li>Outbound (client -&gt; remote): Converts outgoing domain events into GMCP commands and encodes them as Telnet subnegotiations.</li>
 * </ul>
 */
public class GMCPClient implements MUDEventProcessor {

	private final static Logger logger = System.getLogger("mud.client.gmcp");

	private static boolean defaultPackagesRegistered = false;

	private MUDEventPipeline pipeline;
	private final Map<Class<? extends GMCPCommand>, List<Consumer<? extends GMCPCommand>>> typedListeners = new ConcurrentHashMap<>();
	private final List<Consumer<GMCPCommand>> globalListeners = new CopyOnWriteArrayList<>();
	private final Map<String, ResourceDefinition> knownDefinitions = new ConcurrentHashMap<>();

	/*
	 * Some MUDs (IRE, CoffeeMUD) send the content of a room in separate packages
	 * (Room.Players, Room.Mobiles, Char/Room.Items.List). Since the UI expects one
	 * complete room entity list (like mudstd.room.entities), the parts are cached
	 * here and combined. NULL means "never received".
	 */
	private List<EntityItem> roomPlayers;
	private List<EntityItem> roomMobiles;
	private List<EntityItem> roomItems;
	/** Set once the MUD sent "objects" or "people" in Room.Info - from then on, missing keys mean "empty" */
	private boolean roomInfoContentSeen;

	/*
	 * IRE.Tasks sends a complete list, but also single updates. Since the UI
	 * expects the complete quest log, the entries are cached here (by id).
	 */
	private final Map<String, Quest> ireTasks = new LinkedHashMap<>();
	private volatile boolean ireTasksRequested;

	//-------------------------------------------------------------------
	static {
		registerDefaultPackages();
	}

	//-------------------------------------------------------------------
	public GMCPClient() {
	}

	//-------------------------------------------------------------------
	/**
	 * Registers all standard and mudstd GMCP packages in the global {@link GMCPManager}.
	 */
	public static synchronized void registerDefaultPackages() {
		if (defaultPackagesRegistered) {
			return;
		}
		defaultPackagesRegistered = true;
		
		registerPackage(new CorePackage());
		registerPackage(new ClientPackage());
		registerPackage(new ClientMediaPackage());
		registerPackage(new CharPackage());
		registerPackage(new CharItemsPackage());
		registerPackage(new CharLoginPackage());
		registerPackage(new CharSkillsPackage());
		registerPackage(new IRETasksPackage());
		registerPackage(new MudStdCharPackage());
		registerPackage(new RoomPackage());
		registerPackage(new RoomItemsPackage());
		registerPackage(new CommPackage());
		registerPackage(new MudStdFramePackage());
		registerPackage(new MudStdRoomPackage());
		registerPackage(new MUDStdDialogPackage());
//		registerPackage(new MudStdCombatPartyPackage());
//		registerPackage(new MudStdCombatOrderPackage());
		registerPackage(new MudStdResourcesPackage());
		registerPackage(new TilemapPackage());
		registerPackage(new BeipTilemapPackage());
		registerPackage(new TerminalPackage());
		registerPackage(new WebviewPackage());
		registerPackage(new NukeFireMapPackage());
		registerPackage(new MudForgeMapPackage());
	}

	//-------------------------------------------------------------------
	public static void registerPackage(GMCPPackage pkg) {
		GMCPManager.registerPackage(pkg);
	}

	//-------------------------------------------------------------------
	/**
	 * Register a typed listener for a specific GMCP command class or interface.
	 */
	public <T extends GMCPCommand> void registerListener(Class<T> type, Consumer<T> listener) {
		typedListeners.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>()).add(listener);
	}

	//-------------------------------------------------------------------
	/**
	 * Unregister a previously registered typed listener.
	 */
	public <T extends GMCPCommand> void unregisterListener(Class<T> type, Consumer<T> listener) {
		List<Consumer<? extends GMCPCommand>> list = typedListeners.get(type);
		if (list != null) {
			list.remove(listener);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Register a global listener invoked for every received GMCP command.
	 */
	public void registerGlobalListener(Consumer<GMCPCommand> listener) {
		globalListeners.add(listener);
	}

	//-------------------------------------------------------------------
	/**
	 * Unregister a global listener.
	 */
	public void unregisterGlobalListener(Consumer<GMCPCommand> listener) {
		globalListeners.remove(listener);
	}

	//-------------------------------------------------------------------
	public Map<String, ResourceDefinition> getKnownDefinitions() {
		return Collections.unmodifiableMap(knownDefinitions);
	}

	//-------------------------------------------------------------------
	public ResourceDefinition getDefinition(String id) {
		return knownDefinitions.get(id);
	}

	//-------------------------------------------------------------------
	@SuppressWarnings("unchecked")
	public void dispatch(GMCPCommand command) {
		if (command == null) return;

		for (Consumer<GMCPCommand> global : globalListeners) {
			try {
				global.accept(command);
			} catch (Exception e) {
				logger.log(Level.ERROR, "Error in global GMCP listener", e);
			}
		}

		for (Map.Entry<Class<? extends GMCPCommand>, List<Consumer<? extends GMCPCommand>>> entry : typedListeners.entrySet()) {
			if (entry.getKey().isAssignableFrom(command.getClass())) {
				for (Consumer<? extends GMCPCommand> listener : entry.getValue()) {
					try {
						((Consumer<GMCPCommand>) listener).accept(command);
					} catch (Exception e) {
						logger.log(Level.ERROR, "Error in typed GMCP listener for " + entry.getKey().getName(), e);
					}
				}
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Request resource definitions from the server.
	 */
	public void requestResources() {
		send(new ResourcesRequest());
	}

	//-------------------------------------------------------------------
	/**
	 * Send a GMCP command to the remote MUD server via the attached pipeline.
	 */
	public void send(GMCPCommand command) {
		if (pipeline != null) {
			byte[] bytes = command.toNetwork().getBytes(StandardCharsets.UTF_8);
			TelnetSubnegotiationEvent subEv = MUDEventsTelnetEventFactory.INSTANCE.createTelnetSubnegotiationEvent(GMCPHandler.CODE, bytes);
			pipeline.sendToRemote(this, new TelnetCommandEvent(subEv));
		} else {
			logger.log(Level.WARNING, "Cannot send GMCP command, no pipeline attached: {0}", command);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Send a GMCP command with package name and JSON payload to the remote MUD server.
	 */
	public void send(String packageName, String jsonPayload) {
		if (packageName == null || packageName.isBlank()) {
			logger.log(Level.WARNING, "Cannot send GMCP command with empty package name");
			return;
		}
		if (pipeline != null) {
			String netString = (jsonPayload != null && !jsonPayload.isBlank())
					? (packageName.trim() + " " + jsonPayload.trim())
					: packageName.trim();
			byte[] bytes = netString.getBytes(StandardCharsets.UTF_8);
			TelnetSubnegotiationEvent subEv = MUDEventsTelnetEventFactory.INSTANCE.createTelnetSubnegotiationEvent(GMCPHandler.CODE, bytes);
			pipeline.sendToRemote(this, new TelnetCommandEvent(subEv));
		} else {
			logger.log(Level.WARNING, "Cannot send GMCP command, no pipeline attached: {0} {1}", packageName, jsonPayload);
		}
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "GMCP";
	}

	//-------------------------------------------------------------------
	@Override
	public void setPipeline(MUDEventPipeline pipeline) {
		this.pipeline = pipeline;
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		GMCPCommand cmd = null;
		if (event instanceof GMCPCommandEvent gce) {
			cmd = gce.getCommand();
		} else if (event instanceof GMCPCommand c) {
			cmd = c;
		}

		if (cmd != null) {
			logger.log(Level.DEBUG, "GMCPClient inbound GMCP command: {0}", cmd);
			dispatch(cmd);

			// MudForge: a character entering the game is the cue to subscribe the map feed
			if ("char.base".equalsIgnoreCase(cmd.getCommandName())) {
				requestMudForgeRange();
			}
			// Dark Wizardry: fires once on entering the game. Item pulls are answered
			// even without the "config +charitems" stream
			if ("comm.login".equalsIgnoreCase(cmd.getCommandName())) {
				requestItemSnapshot();
			}
			// IRE: Char.Name is sent once after login - ask for the quest log.
			// Servers that do not know IRE.Tasks simply ignore it.
			if ("char.name".equalsIgnoreCase(cmd.getCommandName()) && !ireTasksRequested) {
				ireTasksRequested = true;
				requestTasks();
			}

			// Convert GMCP commands to domain/Fach-Events
			return switch (cmd) {
			case RoomInfo           roomInfo -> rcvRoomInfo(roomInfo, event);
			case RoomContents   roomContents -> List.of(rcvRoomContents(roomContents), event);
			case MudForgeMapView      mfView -> mudForgeRoomContent(mudForge.apply(mfView), event);
			case MudForgeMapUpdate     mfUpd -> mudForgeRoomContent(mudForge.apply(mfUpd), event);
			case ChannelDefinitions chanDefs -> List.of(rcvChannelDefinitions(chanDefs));
			case AardwolfChannel     chanMsg -> List.of(rcvChannelMessage(chanMsg));
			case CommChannelText    chanText -> List.of(new ChannelMessageEvent(chanText.getChannel(), chanText.getTalker(), InlineColorCodes.toAnsi(chanText.getText())));
			case ResourcesDefinition resDefs -> List.of(rcvResourcesDefinition(resDefs), event);
			case ResourcesUpdate      resUpd -> List.of(rcvResourcesUpdate(resUpd), event);
			case GMCPRoomEntities   roomEnts -> List.of(rcvRoomEntities(roomEnts));
			case RoomPlayers         players -> List.of(rcvRoomPlayers(players), event);
			case RoomMobiles         mobiles -> List.of(rcvRoomMobiles(mobiles), event);
			case CharItemsList     itemsList -> List.of(rcvCharItemsList(itemsList));
			case CharInventory     inventory -> (inventory.isRecognized() && inventory.getContainerId() == null)
					? withEvent(rcvCharInventory(inventory), event)
					: List.of(event); // Unknown layout or a single container's content - keep current list
			case CharEquipment     equipment -> List.of(rcvCharEquipment(equipment), event);
			case CharQuests           quests -> List.of(rcvCharQuests(quests), event);
			case TasksList          tasksList -> List.of(rcvTasks(tasksList, true, false), event);
			case TasksUpdate         tasksUpd -> List.of(rcvTasks(tasksUpd, false, false), event);
			case TasksCompleted     tasksDone -> List.of(rcvTasks(tasksDone, false, true), event);
			case MudStdCharQuests mudstdQuest -> List.of(rcvMudStdQuests(mudstdQuest), event);
			case MudStdCharStatsDef    statsDef -> List.of(charTraits.apply(statsDef), event);
			case MudStdCharStatsValues statsVal -> List.of(charTraits.apply(statsVal), event);
			case MudStdCharSkillsDef  skillsDef -> List.of(charTraits.apply(skillsDef), event);
			case MudStdCharSkillsValues skillsVal -> List.of(charTraits.apply(skillsVal), event);
			case Stats             charStats -> withDerived(CharTraitsEvent.Kind.STATS, legacyTraits.applyStats(charStats), event);
			case MaxStats       charMaxStats -> legacyTraits.hasStats()
					? withDerived(CharTraitsEvent.Kind.STATS, legacyTraits.applyMaxStats(charMaxStats), event)
					: noDerivedYet(charMaxStats, event);
			case GenericGMCPCommand  generic -> rcvGeneric(generic, event);
			case CharItemsAdd       itemsAdd -> List.of(rcvCharItemsAdd(itemsAdd));
			case CharItemsRemove    itemsRem -> List.of(rcvCharItemsRemove(itemsRem));
			case CharItemsUpdate    itemsUpd -> List.of(rcvCharItemsUpdate(itemsUpd));
			case ClientMediaPlay   mediaPlay -> List.of(convertMediaPlay(mediaPlay));
			case ClientMediaStop   mediaStop -> List.of(convertMediaStop(mediaStop));
			default -> List.of(event);
			};
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	private EntityListScope toScope(LocationType location) {
		if (location == null) {
			return EntityListScope.INVENTORY;
		}
		return switch (location) {
			case INVENTORY -> EntityListScope.INVENTORY;
			case EQUIPPED -> EntityListScope.EQUIPMENT;
			case ROOM -> EntityListScope.ROOM;
			case CONTAINER -> EntityListScope.INVENTORY;
		};
	}

	//-------------------------------------------------------------------
	private EntityItem toEntityItem(TransmittedEntity e) {
		if (e == null) return null;
		List<EntityAction> actions = new ArrayList<>();
		if (e.getActions() != null) {
			for (org.prelle.mud4j.gmcp.mudstandards.EntityAction act : e.getActions()) {
				if (act == null) continue;
				actions.add(new EntityAction(
						act.getName(),
						act.getCommand(),
						act.getEmoji(),
						act.getColor() != null ? act.getColor().name().toLowerCase() : "normal"
				));
			}
		}
		return new EntityItem(
				e.getId(),
				InlineColorCodes.strip(e.getName()),
				e.getIcon_url(),
				e.getType() != null ? e.getType().name().toLowerCase() : "item",
				e.getKeyword(),
				actions
		);
	}

	//-------------------------------------------------------------------
	/**
	 * Remember Char.MaxStats, but do not show a stats tab with nothing but maxima
	 */
	private List<PipeEvent> noDerivedYet(MaxStats maxStats, PipeEvent event) {
		legacyTraits.applyMaxStats(maxStats);
		return List.of(event);
	}

	//-------------------------------------------------------------------
	/**
	 * MUD specific packages without a class of their own, that can be shown
	 * as stats or skills
	 */
	private List<PipeEvent> rcvGeneric(GenericGMCPCommand generic, PipeEvent event) {
		String name = generic.getCommandName().toLowerCase();
		return switch (name) {
		case "char.base"   -> withDerived(CharTraitsEvent.Kind.STATS, legacyTraits.applyBase(generic.getPayload()), event);
		case "char.worth"  -> withDerived(CharTraitsEvent.Kind.STATS, legacyTraits.applyWorth(generic.getPayload()), event);
		case "char.skills" -> withDerived(CharTraitsEvent.Kind.SKILLS, legacyTraits.applySkills(generic.getPayload()), event);
		default -> List.of(event);
		};
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> withDerived(CharTraitsEvent.Kind kind, LegacyCharTraits.Derived<?> derived, PipeEvent event) {
		if (derived == null) return List.of(event);
		CharTraitsEvent traits = charTraits.applyDerived(kind, derived.definition(), derived.values());
		return (traits != null) ? List.of(traits, event) : List.of(event);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvRoomEntities(GMCPRoomEntities entities) {
		List<EntityItem> items = new ArrayList<>();
		if (entities != null) {
			for (TransmittedEntity e : entities) {
				if (e != null) {
					items.add(toEntityItem(e));
				}
			}
		}
		// A complete list replaces all partial room information
		roomPlayers = null;
		roomMobiles = null;
		roomItems = null;
		return new EntityListEvent(EntityListScope.ROOM, items);
	}

	//-------------------------------------------------------------------
	/** Range of rooms in each direction requested via MudForge.Map.Range */
	public final static int MUDFORGE_RANGE = 12;
	private final MudForgeEntityTracker mudForge = new MudForgeEntityTracker();
	/** State of mudstd.char.stats.* and mudstd.char.skills.* */
	private final CharTraitsTracker charTraits = new CharTraitsTracker();
	private final LegacyCharTraits legacyTraits = new LegacyCharTraits();
	private volatile long lastRoomNum;
	private volatile int mudForgeRequests;
	private volatile long lastMudForgeRequest;

	//-------------------------------------------------------------------
	/**
	 * Subscribe to the MudForge map feed (creatures, players, doors, time and weather).
	 * Servers that do not know the package simply ignore it.
	 */
	/**
	 * Ask for carried and worn items (Char.Items.Inv / Char.Items.Wear)
	 */
	public void requestItemSnapshot() {
		if (pipeline == null) return;
		send("Char.Items.Inv", null);
		send("Char.Items.Wear", null);
	}

	//-------------------------------------------------------------------
	public void requestMudForgeRange() {
		mudForgeRequests++;
		lastMudForgeRequest = System.currentTimeMillis();
		send("MudForge.Map.Range", "{\"x\":" + MUDFORGE_RANGE + ",\"y\":" + MUDFORGE_RANGE + "}");
	}

	//-------------------------------------------------------------------
	public MudForgeEntityTracker getMudForgeEntities() {
		return mudForge;
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> rcvRoomInfo(RoomInfo info, PipeEvent event) {
		lastRoomNum = info.getNum();
		if (mudForge.isActive()) {
			return List.of(event, mudForgeRoomEntities());
		}
		// Room content as part of Room.Info (e.g. Apocalypse6)
		if (info.getObjects() != null || info.getPeople() != null || roomInfoContentSeen) {
			roomInfoContentSeen = true;
			roomMobiles = toRoomEntities(info.getPeople(), "ri-p#", "mobile");
			roomItems   = toRoomEntities(info.getObjects(), "ri-o#", "item");
			return List.of(event, combinedRoomEntities());
		}
		// Not answered yet: ask again a few times (the server may have ignored an early request)
		if (pipeline != null && mudForgeRequests > 0 && mudForgeRequests < 3
				&& System.currentTimeMillis() - lastMudForgeRequest > 3000) {
			requestMudForgeRange();
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	/**
	 * Convert the "objects" or "people" list of Room.Info. Since there are no
	 * ids, the position in the list makes them unique (two rats may be present).
	 */
	private static List<EntityItem> toRoomEntities(List<RoomInfo.RoomContent> list, String idPrefix, String type) {
		List<EntityItem> items = new ArrayList<>();
		if (list == null) return items;
		int i = 0;
		for (RoomInfo.RoomContent c : list) {
			String display = c.getDisplayName();
			if (display == null || display.isBlank()) continue;
			// "name" holds the keywords to address it in commands
			items.add(new EntityItem(idPrefix + (i++), display, null, type, c.getName(), List.of()));
		}
		return items;
	}

	//-------------------------------------------------------------------
	/**
	 * Room.Contents (so far only seen in Realm of Magic). A part that was not
	 * sent keeps its previous content.
	 */
	private PipeEvent rcvRoomContents(RoomContents contents) {
		if (contents.getChars() != null) {
			roomMobiles = contentsToEntities(contents.getChars(), "rc-c#", "mobile");
		}
		if (contents.getObjects() != null) {
			roomItems = contentsToEntities(contents.getObjects(), "rc-o#", "item");
		}
		return combinedRoomEntities();
	}

	//-------------------------------------------------------------------
	private static List<EntityItem> contentsToEntities(List<RoomContents.Entry> list, String idPrefix, String type) {
		List<EntityItem> items = new ArrayList<>();
		int i = 0;
		for (RoomContents.Entry e : list) {
			i++;
			// Ids need not be unique (two identical objects) - the position makes them unique
			String id = idPrefix + i + ((e.getId() != null) ? ("#" + e.getId()) : "");
			// No actions available from this source
			items.add(new EntityItem(id, e.getName(), null, type, e.getKeyword(), List.of()));
		}
		return items;
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> mudForgeRoomContent(java.util.Set<Integer> changedRooms, PipeEvent event) {
		if (lastRoomNum >= Integer.MIN_VALUE && lastRoomNum <= Integer.MAX_VALUE && changedRooms.contains((int) lastRoomNum)) {
			return List.of(event, mudForgeRoomEntities());
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	/**
	 * Creatures and players MudForge reports for the current room
	 */
	private PipeEvent mudForgeRoomEntities() {
		List<EntityItem> items = new ArrayList<>();
		if (lastRoomNum >= Integer.MIN_VALUE && lastRoomNum <= Integer.MAX_VALUE) {
			for (MudForgeMapEntity e : mudForge.inRoom((int) lastRoomNum)) {
				if (e.getName() == null || e.getName().isBlank()) continue;
				String type = e.isPlayer() ? "player" : "mobile";
				StringBuilder name = new StringBuilder(e.getName());
				if (e.getLevel() > 0) name.append(" [").append(e.getLevel()).append("]");
				if (e.getRank() >= 2) name.append(" \u2620");       // boss
				else if (e.getRank() == 1) name.append(" \u2605");  // miniboss
				if (e.isShop()) name.append(" \u2696");
				// No actions available from this source
				items.add(new EntityItem("mf#" + e.getId(), name.toString(), null, type, null, List.of()));
			}
		}
		return new EntityListEvent(EntityListScope.ROOM, items);
	}

	//-------------------------------------------------------------------
	/**
	 * Combine the separately received parts of the room content into one list
	 */
	private PipeEvent combinedRoomEntities() {
		List<EntityItem> all = new ArrayList<>();
		if (roomPlayers != null) all.addAll(roomPlayers);
		if (roomMobiles != null) all.addAll(roomMobiles);
		if (roomItems != null) all.addAll(roomItems);
		return new EntityListEvent(EntityListScope.ROOM, all);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvRoomPlayers(RoomPlayers players) {
		List<EntityItem> items = new ArrayList<>();
		for (Player p : players) {
			if (p == null || p.getName() == null) continue;
			String display = (p.getFullname() != null && !p.getFullname().isBlank()) ? p.getFullname() : p.getName();
			// No actions available from this source
			items.add(new EntityItem(p.getName(), display, null, "player", p.getName(), List.of()));
		}
		roomPlayers = items;
		return combinedRoomEntities();
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvRoomMobiles(RoomMobiles mobiles) {
		List<EntityItem> items = new ArrayList<>();
		if (mobiles.getMobiles() != null) {
			for (RoomMobiles.Mobile m : mobiles.getMobiles()) {
				if (m == null || m.getName() == null) continue;
				String id = (m.getId() != null) ? m.getId() : m.getName();
				// No actions available from this source
				items.add(new EntityItem(id, m.getName(), null, "mobile", null, List.of()));
			}
		}
		roomMobiles = items;
		return combinedRoomEntities();
	}

	//-------------------------------------------------------------------
	/**
	 * Char.Inventory contains carried and worn items. Since there is no separate
	 * equipment view, all items go to the inventory; worn/wielded ones are marked,
	 * items inside a container (SWmud bags) are indented.
	 */
	private static List<PipeEvent> withEvent(List<PipeEvent> list, PipeEvent event) {
		List<PipeEvent> ret = new ArrayList<>(list);
		ret.add(event);
		return ret;
	}

	//-------------------------------------------------------------------
	/** Set once a MUD has reported equipment - from then on, an empty list is news */
	private boolean equipmentSeen;

	//-------------------------------------------------------------------
	/**
	 * Char.Equipment (so far only seen in Apocalypse 6) always contains the complete
	 * equipment by wear slot. Items held in hand get the type "item.wielded", all
	 * others "item.worn" - so a UI may pick a hand or a figure as placeholder icon.
	 */
	private PipeEvent rcvCharEquipment(CharEquipment equipment) {
		List<EntityItem> items = new ArrayList<>();
		if (equipment.getEquipment() != null) {
			for (Map.Entry<String, CharEquipment.Item> e : equipment.getEquipment().entrySet()) {
				CharEquipment.Item it = e.getValue();
				String display = it.getDisplayName();
				if (display == null || display.isBlank()) continue;
				String type = CharEquipment.isHandSlot(e.getKey()) ? "item.wielded" : "item.worn";
				// "name" holds the keywords to address it in commands - no actions available from this source
				items.add(new EntityItem("eq#" + e.getKey(), display, null, type, it.getName(), List.of()));
			}
		}
		equipmentSeen = true;
		return new EntityListEvent(EntityListScope.EQUIPMENT, items);
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> rcvCharInventory(CharInventory inventory) {
		List<EntityItem> items = new ArrayList<>();
		List<EntityItem> equipped = new ArrayList<>();
		if (inventory.getItems() != null) {
			int pos = 0;
			for (CharInventory.Item it : inventory.getItems()) {
				pos++;
				if (it == null || it.getName() == null || it.getName().isBlank()) continue;
				String name = it.getName();
				boolean equip = it.isWielded() || it.isWorn();
				if (it.isWielded()) {
					name += " (wielded)";
				}
				if (it.getContainer() != null) {
					name = "  \u2514 " + name;
				}
				// Some MUDs send names only - those need not be unique
				String id = (it.getId() != null && !it.getId().isBlank()) ? it.getId() : ("inv#" + pos);
				// Icon is only a name, no URL - and no actions available from this source
				(equip ? equipped : items).add(new EntityItem(id, name, null, "item", null, List.of()));
			}
		}
		List<PipeEvent> ret = new ArrayList<>();
		ret.add(new EntityListEvent(EntityListScope.INVENTORY, items));
		if (!equipped.isEmpty() || equipmentSeen) {
			equipmentSeen = true;
			ret.add(new EntityListEvent(EntityListScope.EQUIPMENT, equipped));
		}
		return ret;
	}

	//-------------------------------------------------------------------
	/**
	 * Char.Quests always contains the complete quest log. The command attached
	 * to objectives (a hint for beginners) is not part of the domain model.
	 */
	private PipeEvent rcvCharQuests(CharQuests charQuests) {
		List<Quest> quests = new ArrayList<>();
		if (charQuests.getQuests() != null) {
			for (CharQuests.Quest q : charQuests.getQuests()) {
				if (q == null) continue;
				List<QuestObjective> objectives = new ArrayList<>();
				if (q.getObjectives() != null) {
					for (CharQuests.Objective o : q.getObjectives()) {
						if (o == null) continue;
						// Only objectives that count something have a progress
						boolean counting = o.getRequired() > 1;
						objectives.add(new QuestObjective(null, o.getDesc(), null, o.isDone(),
								counting ? o.getCurrent() : null,
								counting ? o.getRequired() : null));
					}
				}
				String name = (q.getName() != null) ? q.getName() : q.getId();
				QuestState state = q.isFailed() ? QuestState.FAILED : (q.isComplete() ? QuestState.COMPLETED : QuestState.ACTIVE);
				quests.add(new Quest(q.getId(), name, null, QuestType.QUEST, null, state, q.getPriority(), List.of(), objectives));
			}
		}
		return new QuestListEvent(quests);
	}

	//-------------------------------------------------------------------
	/**
	 * mudstd.char.quests always contains the complete quest log
	 */
	private PipeEvent rcvMudStdQuests(MudStdCharQuests received) {
		List<Quest> quests = new ArrayList<>();
		for (TransmittedQuest tq : received) {
			if (tq == null || tq.getId() == null) continue;
			quests.add(tq.toQuest());
		}
		return new QuestListEvent(quests);
	}

	//-------------------------------------------------------------------
	/**
	 * Ask an IRE server for the quest log (IRE.Tasks.Request)
	 */
	public void requestTasks() {
		if (pipeline == null) return;
		send(new TasksRequest());
	}

	//-------------------------------------------------------------------
	private static QuestType toQuestType(String ireType) {
		if (ireType == null) return QuestType.QUEST;
		String t = ireType.trim().toLowerCase();
		if (t.startsWith("achievement")) return QuestType.ACHIEVEMENT;
		if (t.startsWith("task")) return QuestType.TASK;
		return QuestType.QUEST;
	}

	//-------------------------------------------------------------------
	/**
	 * IRE.Tasks.List replaces the cached list, IRE.Tasks.Update and
	 * IRE.Tasks.Completed only change single entries. In all cases the
	 * complete quest log is emitted.
	 * @param replace   TRUE, if the list replaces all known entries
	 * @param completed TRUE, if all contained entries are to be marked completed
	 */
	private PipeEvent rcvTasks(List<Task> tasks, boolean replace, boolean completed) {
		synchronized (ireTasks) {
			if (replace) {
				ireTasks.clear();
			}
			for (Task t : tasks) {
				if (t == null) continue;
				String id = (t.getId() != null) ? t.getId() : t.getName();
				if (id == null) continue;
				String name = (t.getName() != null) ? t.getName() : id;
				String desc = (t.getDesc() != null && !t.getDesc().isBlank()) ? t.getDesc() : null;
				String cmd  = (t.getCmd() != null && !t.getCmd().isBlank()) ? t.getCmd() : null;
				String group = (t.getGroup() != null && !t.getGroup().isBlank()) ? t.getGroup() : null;
				QuestState state = (completed || t.isCompleted()) ? QuestState.COMPLETED : QuestState.ACTIVE;
				// The IRE command shows more information on the entry
				List<EntityAction> actions = (cmd != null) ? List.of(new EntityAction("Info", cmd, null, "normal")) : List.of();
				ireTasks.put(id, new Quest(id, name, desc, toQuestType(t.getType()), group, state, null, actions, List.of()));
			}
			return new QuestListEvent(new ArrayList<>(ireTasks.values()));
		}
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsList(CharItemsList list) {
		EntityListScope scope = toScope(list.getLocation());
		List<EntityItem> items = new ArrayList<>();
		if (list.getItems() != null) {
			for (TransmittedEntity e : list.getItems()) {
				if (e != null) {
					items.add(toEntityItem(e));
				}
			}
		}
		if (scope == EntityListScope.ROOM) {
			roomItems = items;
			return combinedRoomEntities();
		}
		return new EntityListEvent(scope, items);
	}

	//-------------------------------------------------------------------
	private void removeCachedRoomItem(String id, String name) {
		if (roomItems == null) return;
		roomItems.removeIf(i -> (id != null) ? id.equals(i.id()) : (name != null && name.equals(i.name())));
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsAdd(CharItemsAdd add) {
		EntityListScope scope = toScope(add.getLocation());
		EntityItem item = toEntityItem(add.getItem());
		if (scope == EntityListScope.ROOM && item != null) {
			if (roomItems == null) roomItems = new ArrayList<>();
			removeCachedRoomItem(item.id(), item.name());
			roomItems.add(item);
		}
		return new EntityListAddEvent(scope, item);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsRemove(CharItemsRemove remove) {
		EntityListScope scope = toScope(remove.getLocation());
		String id = remove.getItem() != null ? remove.getItem().getId() : null;
		String name = remove.getItem() != null ? remove.getItem().getName() : null;
		if (scope == EntityListScope.ROOM) {
			removeCachedRoomItem(id, name);
		}
		return new EntityListRemoveEvent(scope, id, name);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvCharItemsUpdate(CharItemsUpdate update) {
		EntityListScope scope = toScope(update.getLocation());
		EntityItem item = toEntityItem(update.getItem());
		if (scope == EntityListScope.ROOM && item != null && roomItems != null) {
			removeCachedRoomItem(item.id(), item.name());
			roomItems.add(item);
		}
		return new EntityListAddEvent(scope, item);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvChannelDefinitions(ChannelDefinitions chanDefs) {
		List<ChannelDefinition> list = new ArrayList<>();
		for (ChannelDefinitions.ChannelDef cd : chanDefs) {
			list.add(new ChannelDefinition(cd.chan, cd.label, cd.type, cd.color, cd.colorANSI));
		}
		return new ChannelDefinitionsEvent(list);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvChannelMessage(AardwolfChannel chanMsg) {
		return new ChannelMessageEvent(chanMsg.getChan(), chanMsg.getPlayer(), InlineColorCodes.toAnsi(chanMsg.getDisplayText()));
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvResourcesDefinition(ResourcesDefinition resDefs) {
		List<ResourceDefinition> defList = new ArrayList<>();
		for (ResourceDef rd : resDefs) {
			ResourceDefinition def = new ResourceDefinition(rd.getId(), rd.getLabel(), rd.getAbbrev(), rd.getColor());
			knownDefinitions.put(def.getId(), def);
			defList.add(def);
		}
		String[] keysToShow = resDefs.stream().map(ResourceDef::getId).toArray(String[]::new);
		return new ResourceDefinitionEvent(defList, keysToShow);
	}

	//-------------------------------------------------------------------
	private PipeEvent rcvResourcesUpdate(ResourcesUpdate resUpd) {
		Map<String, Resource> resourcesMap = new LinkedHashMap<>();
		for (UpdatedResource ur : resUpd) {
			Resource rsrc = new Resource(ur.getId(), ur.getMax(), ur.getCurrent(), ur.getBlocked(), ur.getExhausted());
			ResourceDefinition def = knownDefinitions.get(ur.getId());
			if (def != null) {
				rsrc.setDefinition(def);
			}
			resourcesMap.put(ur.getId(), rsrc);
		}
		return new ResourceUpdateEvent(resourcesMap);
	}

	//-------------------------------------------------------------------
	private static MediaType convertMediaType(ClientMediaPlay.Type type) {
		if (type == null) return null;
		return switch (type) {
		case SOUND -> MediaType.SOUND;
		case MUSIC -> MediaType.MUSIC;
		case VIDEO -> MediaType.VIDEO;
		};
	}

	//-------------------------------------------------------------------
	/**
	 * Convert GMCP <code>Client.Media.Play</code> into the protocol independent
	 * {@link PlayMediaEvent}.
	 */
	static PlayMediaEvent convertMediaPlay(ClientMediaPlay play) {
		MediaType type = convertMediaType(play.type);
		return new PlayMediaEvent(
				play.name,
				play.url,
				(type != null) ? type : MediaType.SOUND,
				(play.volume != null) ? play.volume : PlayMediaEvent.DEFAULT_VOLUME,
				play.loops,
				(play.priority != null) ? play.priority : PlayMediaEvent.DEFAULT_PRIORITY,
				play.cont,
				play.key,
				play.tag);
	}

	//-------------------------------------------------------------------
	/**
	 * Convert GMCP <code>Client.Media.Stop</code> into the protocol independent
	 * {@link StopMediaEvent}.
	 */
	static StopMediaEvent convertMediaStop(ClientMediaStop stop) {
		Integer fadeout = stop.fadeout;
		if (fadeout == null && stop.fadeaway) {
			fadeout = 5000; // Default duration from the Client.Media specification
		}
		return new StopMediaEvent(stop.name, convertMediaType(stop.type), stop.key, stop.tag, stop.priority, fadeout);
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return switch (event) {
		case ResourceDefinitionEvent resDefEv -> processOutboundResourceDefinition(resDefEv);
		case ResourceUpdateEvent resUpdEv -> processOutboundResourceUpdate(resUpdEv);
		case GMCPCommand cmd -> processOutboundGMCPCommand(cmd);
		default -> List.of(event);
		};
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processOutboundResourceDefinition(ResourceDefinitionEvent resDefEv) {
		logger.log(Level.DEBUG, "GMCPClient outbound ResourceDefinitionEvent");
		List<ResourceDef> defsList = new ArrayList<>();
		List<String> toShow = resDefEv.keysToShow() != null ? List.of(resDefEv.keysToShow()) : null;
		if (resDefEv.data() != null) {
			for (ResourceDefinition def : resDefEv.data()) {
				if (toShow == null || toShow.contains(def.getId())) {
					ResourceDef rd = new ResourceDef();
					rd.setId(def.getId());
					rd.setLabel(def.getName());
					rd.setAbbrev(def.getShortName());
					rd.setColor(def.getRgb());
					defsList.add(rd);
				}
			}
		}
		ResourcesDefinition cmd = new ResourcesDefinition();
		cmd.addAll(defsList);
		return processOutboundGMCPCommand(cmd);
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processOutboundResourceUpdate(ResourceUpdateEvent resUpdEv) {
		logger.log(Level.DEBUG, "GMCPClient outbound ResourceUpdateEvent");
		List<UpdatedResource> updates = new ArrayList<>();
		if (resUpdEv.resources() != null) {
			for (Resource rsrc : resUpdEv.resources().values()) {
				if (rsrc != null) {
					UpdatedResource ur = new UpdatedResource(
						rsrc.getDefinitionKey(),
						rsrc.getMax(),
						rsrc.getCurrent(),
						rsrc.getBlocked(),
						rsrc.getExhausted()
					);
					updates.add(ur);
				}
			}
		}
		ResourcesUpdate cmd = new ResourcesUpdate();
		cmd.addAll(updates);
		return processOutboundGMCPCommand(cmd);
	}

	//-------------------------------------------------------------------
	private List<PipeEvent> processOutboundGMCPCommand(GMCPCommand cmd) {
		logger.log(Level.DEBUG, "GMCPClient outbound GMCPCommand: {0}", cmd.getCommandName());
		byte[] bytes = cmd.toNetwork().getBytes(StandardCharsets.UTF_8);
		TelnetSubnegotiationEvent subEv = MUDEventsTelnetEventFactory.INSTANCE.createTelnetSubnegotiationEvent(GMCPHandler.CODE, bytes);
		return List.of(new TelnetCommandEvent(subEv));
	}

}
