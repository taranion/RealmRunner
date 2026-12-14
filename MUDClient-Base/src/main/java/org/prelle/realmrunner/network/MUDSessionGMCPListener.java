package org.prelle.realmrunner.network;

import org.prelle.mud4j.gmcp.Char.Stats;
import org.prelle.mud4j.gmcp.Char.Vitals;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.beip.BeipTilemapData;
import org.prelle.mud4j.gmcp.beip.BeipTilemapInfo;

/**
 *
 */
public interface MUDSessionGMCPListener {

	public void gmcpReceivedRoomInfo(RoomInfo info);

	public void gmcpReceivedVitals(Vitals value);

	public void gmcpReceivedStats(Stats value);

	public void gmcpBeipTilemapInfo(BeipTilemapInfo info);

	public void gmcpBeipTilemapUpdate(BeipTilemapData data);

}
