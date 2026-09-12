package org.prelle.realmrunner.wasm;

import java.util.List;
import java.util.function.Consumer;

import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.PipeEvent;
import org.prelle.realmrunner.network.MUDConnection;

/**
 * WebAssembly browser transport implementation of MUDConnection.
 * Bridges incoming binary frames from JS WebSocket to the pipeline,
 * and passes outgoing binary frames to the JS binary send listener.
 */
public class WasmBrowserTransport extends MUDConnection {

	private Consumer<byte[]> binaryOut;
	private boolean connected = false;

	public WasmBrowserTransport() {
		this.supportsTelnet = true;
	}

	public void setBinaryOut(Consumer<byte[]> binaryOut) {
		this.binaryOut = binaryOut;
	}

	@Override
	public String getName() {
		return "WasmBrowserTransport";
	}

	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		return List.of(event);
	}

	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		if (event instanceof BinaryDataEvent binary) {
			byte[] data = binary.getData();
			if (binaryOut != null && data != null && data.length > 0) {
				binaryOut.accept(data);
			}
			return List.of();
		}
		return List.of(event);
	}

	public void feedBinaryData(byte[] data) {
		if (pipeline != null && data != null) {
			pipeline.fireReceive(new BinaryDataEvent(data));
		}
	}

	@Override
	public void start() {
		this.connected = true;
	}

	@Override
	public void close() {
		this.connected = false;
	}

	public boolean isConnected() {
		return connected;
	}
}
