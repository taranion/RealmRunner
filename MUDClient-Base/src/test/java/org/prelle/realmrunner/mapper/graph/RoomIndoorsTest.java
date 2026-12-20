package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

import com.google.gson.Gson;

/**
 * Indoor/outdoor flag of a room is kept apart from its terrain
 */
public class RoomIndoorsTest {

	private final static Gson GSON = new Gson();

	/** IRE (Starmourn): terrain in "environment", indoor flag in "details" */
	private final static String STARMOURN = "{ \"num\": 15499, \"name\": \"At the entrance of a small satellite city.\", \"area\": \"Approaching an asteroid city\", \"environment\": \"asteroid\", \"coords\": \"124,-1,-2,0\", \"map\": \"www.starmourn.com/irex/maps/clientmap.php?map=124&building=0&level=0 8 5\", \"details\": [ \"indoors\" ], \"exits\": { \"w\": 15533 } }";
	/** Aardwolf: indoor flag in "outside" */
	private final static String AARDWOLF = "{ \"num\": 35304, \"name\": \"Pathway around the academy\", \"zone\": \"academy\", \"terrain\": \"field\", \"outside\" : 1, \"details\": \"\", \"exits\": { \"e\": 35305 } }";
	private final static String AARDWOLF_INSIDE = "{ \"num\": 35310, \"name\": \"Academy Hall\", \"zone\": \"academy\", \"terrain\": \"inside\", \"outside\" : 0, \"exits\": { \"w\": 35304 } }";
	/** Neither details nor outside - terrain "inside" is the only hint */
	private final static String TERRAIN_ONLY = "{ \"num\": 7, \"name\": \"A Hall\", \"area\": \"Somewhere\", \"environment\": \"inside\", \"exits\": { } }";

	private WorldMap world;

	//-------------------------------------------------------------------
	@BeforeEach
	public void setUp() {
		world = new WorldMap();
	}

	private RoomNode merge(String json) {
		return RoomInfoAdapter.merge(world, GSON.fromJson(json, RoomInfo.class)).getCurrentRoom();
	}

	//-------------------------------------------------------------------
	@Test
	public void testStarmournDetails() {
		RoomNode room = merge(STARMOURN);
		assertEquals("asteroid", room.getTerrain());
		assertEquals(Boolean.TRUE, room.getIndoors());
		assertTrue(room.isIndoors());
	}

	//-------------------------------------------------------------------
	@Test
	public void testAardwolfOutside() {
		RoomNode out = merge(AARDWOLF);
		assertEquals("field", out.getTerrain());
		assertEquals(Boolean.FALSE, out.getIndoors());
		assertFalse(out.isIndoors());

		RoomNode in = merge(AARDWOLF_INSIDE);
		assertEquals(Boolean.TRUE, in.getIndoors());
		assertTrue(in.isIndoors());
	}

	//-------------------------------------------------------------------
	@Test
	public void testTerrainFallback() {
		RoomNode room = merge(TERRAIN_ONLY);
		assertNull(room.getIndoors());
		assertTrue(room.isIndoors());
	}

}
