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
