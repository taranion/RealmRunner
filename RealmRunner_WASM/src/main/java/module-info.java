module org.prelle.realmrunner.wasm {
	exports org.prelle.realmrunner.wasm;

	requires transitive org.prelle.mud.client.base;
	requires java.logging;
	requires static lombok;
	requires org.prelle.mudevents;

	provides java.lang.System.LoggerFinder with org.prelle.realmrunner.wasm.WasmLoggerFinder;
}
