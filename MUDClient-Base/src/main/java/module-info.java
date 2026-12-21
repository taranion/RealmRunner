module org.prelle.mud.client.base {
	exports org.prelle.realmrunner.network;
	exports org.prelle.realmrunner.debug;
	exports org.prelle.realmrunner.link;
	exports org.prelle.realmrunner.directory;
	exports org.prelle.realmrunner.feature.translate;
	exports org.prelle.realmrunner.feature.trigger;
	exports org.prelle.realmrunner.feature.tts;
	exports org.prelle.realmrunner.gmcp;
	exports org.prelle.realmrunner.mapper;
	exports org.prelle.realmrunner.mapper.graph;
	exports org.prelle.realmrunner.mapper.mmp;
	exports org.prelle.realmrunner.media;
	exports org.prelle.realmrunner.mssp;
	exports org.prelle.realmrunner.mxp;

	opens org.prelle.realmrunner.mapper.mmp to simple.persist;

	requires org.prelle.gmcp;
	requires simple.persist;
	requires transitive org.prelle.libansi;
	requires transitive org.prelle.libterminal;
	requires transitive org.prelle.telnet;
	requires org.yaml.snakeyaml;
	requires lombok;
	requires org.prelle.mudansi;
	requires jakarta.websocket.client;
	requires org.prelle.libmxp;
	requires langchain4j.core;
	requires langchain4j.ollama;
	requires transitive org.prelle.mudevents;
	requires com.google.gson;
	requires org.prelle.muddown;
	requires java.net.http;
	requires java.xml;
	requires transitive java.desktop;
	requires jlayer;
	requires org.chocosolver.solver;

	uses org.prelle.realmrunner.directory.MudDirectorySource;
	provides org.prelle.realmrunner.directory.MudDirectorySource with org.prelle.realmrunner.directory.LocitermSource;

}