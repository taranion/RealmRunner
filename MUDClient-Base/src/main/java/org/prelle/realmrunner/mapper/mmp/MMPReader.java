package org.prelle.realmrunner.mapper.mmp;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPArea;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPCoord;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPEnvironment;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPExit;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPRoom;

/**
 * Streaming (StAX) reader for MMP XML documents. Much faster than the reflective
 * SimplePersist mapping on large maps (IRE maps have several thousand rooms) and
 * tolerant towards unknown elements and attributes.
 * <p>
 * DTDs and external entities are disabled, since maps are downloaded from
 * remote servers.
 */
public class MMPReader {

    private static final XMLInputFactory FACTORY = createFactory();

    //-------------------------------------------------------------------
    private static XMLInputFactory createFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.FALSE);
        return factory;
    }

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(InputStream in) throws IOException {
        try {
            XMLStreamReader reader = FACTORY.createXMLStreamReader(in);
            try {
                return read(reader);
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            throw new IOException("Invalid MMP XML: " + e.getMessage(), e);
        }
    }

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(Reader in) throws IOException {
        try {
            XMLStreamReader reader = FACTORY.createXMLStreamReader(in);
            try {
                return read(reader);
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            throw new IOException("Invalid MMP XML: " + e.getMessage(), e);
        }
    }

    //-------------------------------------------------------------------
    private static MUDMappingProtocol read(XMLStreamReader reader) throws XMLStreamException, IOException {
        MUDMappingProtocol mmp = new MUDMappingProtocol();
        boolean rootSeen = false;
        String section = null;   // areas, rooms, environments
        MMPRoom room = null;

        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                String tag = reader.getLocalName();
                if (!rootSeen) {
                    if (!"map".equals(tag)) {
                        throw new IOException("Not an MMP document - root element is <" + tag + ">");
                    }
                    rootSeen = true;
                    continue;
                }
                switch (tag) {
                    case "areas", "rooms", "environments" -> section = tag;
                    case "area" -> {
                        if ("areas".equals(section)) {
                            MMPArea area = new MMPArea();
                            area.id = attr(reader, "id");
                            area.name = attr(reader, "name");
                            area.x = intAttr(reader, "x");
                            area.y = intAttr(reader, "y");
                            mmp.areas.add(area);
                        }
                    }
                    case "environment" -> {
                        if ("environments".equals(section)) {
                            MMPEnvironment env = new MMPEnvironment();
                            env.id = attr(reader, "id");
                            env.name = attr(reader, "name");
                            env.color = attr(reader, "color");
                            env.htmlcolor = attr(reader, "htmlcolor");
                            mmp.environments.add(env);
                        }
                    }
                    case "room" -> {
                        room = new MMPRoom();
                        room.id = attr(reader, "id");
                        room.area = attr(reader, "area");
                        room.title = attr(reader, "title");
                        room.environment = attr(reader, "environment");
                        room.color = attr(reader, "color");
                        room.important = intAttr(reader, "important");
                        room.marker = attr(reader, "marker");
                        room.markerdir = attr(reader, "markerdir");
                        mmp.rooms.add(room);
                    }
                    case "coord" -> {
                        if (room != null) {
                            MMPCoord coord = new MMPCoord();
                            Integer x = intAttr(reader, "x");
                            Integer y = intAttr(reader, "y");
                            coord.x = (x != null) ? x : 0;
                            coord.y = (y != null) ? y : 0;
                            coord.z = intAttr(reader, "z");
                            room.coord = coord;
                        }
                    }
                    case "exit" -> {
                        if (room != null) {
                            MMPExit exit = new MMPExit();
                            exit.direction = attr(reader, "direction");
                            exit.target = attr(reader, "target");
                            exit.tgarea = attr(reader, "tgarea");
                            exit.door = intAttr(reader, "door");
                            exit.hidden = intAttr(reader, "hidden");
                            room.exits.add(exit);
                        }
                    }
                    default -> { /* unknown element - ignore */ }
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                String tag = reader.getLocalName();
                switch (tag) {
                    case "areas", "rooms", "environments" -> section = null;
                    case "room" -> room = null;
                    default -> { }
                }
            }
        }
        if (!rootSeen) {
            throw new IOException("Not an MMP document - no <map> root element");
        }
        return mmp;
    }

    //-------------------------------------------------------------------
    private static String attr(XMLStreamReader reader, String name) {
        String value = reader.getAttributeValue(null, name);
        return (value != null) ? value.trim() : null;
    }

    //-------------------------------------------------------------------
    private static Integer intAttr(XMLStreamReader reader, String name) {
        String value = attr(reader, name);
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

}
