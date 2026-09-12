package org.prelle.realmrunner.network;

import org.prelle.muddown.MessageEnvelope;
import org.prelle.mudevents.PipeEvent;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Wraps a MUDDown MessageEnvelope as a PipeEvent.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class MUDDownMessageEvent implements PipeEvent {
	
	private MessageEnvelope message;

	@Override
	public String toString() {
		return "MUDDown(" + (message != null ? message.getType() : "null") + ")";
	}

}
