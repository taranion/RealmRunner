package de.log4j.mudclient;

import org.prelle.realmrunner.media.MSPProcessor;
import org.prelle.realmrunner.media.MediaType;
import org.prelle.realmrunner.media.PlayMediaEvent;

public class MXPStreamTest {

	public MXPStreamTest() {
		// TODO Auto-generated constructor stub
	}

	public static void main(String[] args) {
		// TODO Auto-generated method stub
		String msp = "'doors/open.wav' V=30 U='http://www.realmofmagic.org/msp/doors/open.wav'";

		PlayMediaEvent command = MSPProcessor.parse(MediaType.SOUND, msp, null);
		System.out.println(command);
	}

}
