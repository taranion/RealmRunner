package org.prelle.realmrunner.network;

import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;

import lombok.Getter;

/**
 * 
 */
public abstract class MUDConnection implements MUDEventProcessor {
	
	protected MUDEventPipeline pipeline;
	@Getter protected boolean supportsTelnet;
	@Getter protected boolean supportsMUDDown;
	
	//-------------------------------------------------------------------
	protected MUDConnection() {
	}
	
	//-------------------------------------------------------------------
	@Override
	public void setPipeline(MUDEventPipeline pipeline) {
		this.pipeline = pipeline;
	}

	public MUDEventPipeline getPipeline() {
		return pipeline;
	}

	public abstract void start();
	
	public abstract void close();
	
}
