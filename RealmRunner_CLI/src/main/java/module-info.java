module org.prelle.realmrunner_cli {
	exports org.prelle.realmrunner.terminal;

	requires java.desktop;
	requires org.prelle.gmcp;
	requires org.prelle.libansi;
	requires org.prelle.libterminal;
	requires org.prelle.libterminal.console;
	requires org.prelle.mudansi;
	requires org.prelle.telnet;
	requires org.yaml.snakeyaml;
	requires org.prelle.mud.client.base;
	requires graphicmud.core;
	requires graphicmud.tiles.swing;
	requires org.graalvm.nativeimage;
	requires org.prelle.libmxp;
	
	uses java.lang.System.LoggerFinder;
}