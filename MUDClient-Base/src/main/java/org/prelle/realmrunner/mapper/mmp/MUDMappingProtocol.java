package org.prelle.realmrunner.mapper.mmp;

import java.util.ArrayList;
import java.util.List;

import org.prelle.simplepersist.Attribute;
import org.prelle.simplepersist.Element;
import org.prelle.simplepersist.ElementList;
import org.prelle.simplepersist.Root;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Data structures for the MUD Mapping Protocol (MMP) XML format.
 * Compatible with GraphicMUD and Iron Realms Entertainment (IRE) map exports.
 */
@Getter
@Setter
@ToString
@NoArgsConstructor
@AllArgsConstructor
@Root(name = "map")
public class MUDMappingProtocol {

    @Getter
    @Setter
    @ToString
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MMPCoord {
        @Attribute
        public int x;
        @Attribute
        public int y;
        @Attribute(required = false)
        public Integer z;
    }

    @Getter
    @Setter
    @ToString
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MMPExit {
        @Attribute
        public String direction;
        @Attribute
        public String target;
        /** IRE: area id of the target room, if it lies in another area */
        @Attribute(required = false)
        public String tgarea;
        /** IRE/Mudlet door state: 1=open, 2=closed, 3=locked */
        @Attribute(required = false)
        public Integer door;
        /** IRE: 1 if the exit is hidden */
        @Attribute(required = false)
        public Integer hidden;
    }

    @Getter
    @Setter
    @ToString
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MMPArea {
        @Attribute
        public String id;
        @Attribute
        public String name;
        /** IRE: map offset of the area (usually 0) */
        @Attribute(required = false)
        public Integer x;
        @Attribute(required = false)
        public Integer y;
    }

    @Getter
    @Setter
    @ToString
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MMPEnvironment {
        @Attribute
        public String id;
        @Attribute
        public String name;
        @Attribute(required = false)
        public String color;
        /** IRE: color as HTML hex code, e.g. "#d7875f" */
        @Attribute(required = false)
        public String htmlcolor;
    }

    @Getter
    @Setter
    @ToString
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MMPRoom {
        @Attribute
        public String id;
        @Attribute(required = false)
        public String area;
        @Attribute(required = false)
        public String title;
        @Attribute(required = false)
        public String environment;
        /** IRE: individual room color, e.g. "#34" */
        @Attribute(required = false)
        public String color;
        /** IRE: 1 for important rooms (landmarks) */
        @Attribute(required = false)
        public Integer important;
        /** IRE: map marker, e.g. "clear" */
        @Attribute(required = false)
        public String marker;
        /** IRE: direction the marker points to */
        @Attribute(required = false)
        public String markerdir;
        @Element(required = false)
        public MMPCoord coord;
        @ElementList(entry = "exit", type = MMPExit.class, inline = true, required = false)
        public List<MMPExit> exits = new ArrayList<>();
    }

    @ElementList(entry = "area", type = MMPArea.class, required = false)
    public List<MMPArea> areas = new ArrayList<>();

    @ElementList(entry = "room", type = MMPRoom.class, required = false)
    public List<MMPRoom> rooms = new ArrayList<>();

    @ElementList(entry = "environment", type = MMPEnvironment.class, required = false)
    public List<MMPEnvironment> environments = new ArrayList<>();

}
