package org.prelle.mudclient.jfx.frame;

import javafx.scene.Node;

/**
 * Representation of an active frame managed by FrameManager.
 * Supports dimensioning (e.g. height for top/bottom, width for left/right)
 * and hierarchical parent-child splitting.
 */
public class MUDFrame {
    private final String id;
    private String title;
    private FramePosition position;
    private final FrameContentType contentType;
    private Node contentNode;
    private Integer width;
    private Integer height;
    private String parentId;
    private boolean closable = true;

    public MUDFrame(String id, String title, FramePosition position, FrameContentType contentType, Node contentNode) {
        this.id = id;
        this.title = title != null ? title : id;
        this.position = position != null ? position : FramePosition.RIGHT;
        this.contentType = contentType;
        this.contentNode = contentNode;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public FramePosition getPosition() {
        return position;
    }

    public void setPosition(FramePosition position) {
        this.position = position;
    }

    public FrameContentType getContentType() {
        return contentType;
    }

    public Node getContentNode() {
        return contentNode;
    }

    public void setContentNode(Node contentNode) {
        this.contentNode = contentNode;
    }

    public Integer getWidth() {
        return width;
    }

    public void setWidth(Integer width) {
        this.width = width;
    }

    public Integer getHeight() {
        return height;
    }

    public void setHeight(Integer height) {
        this.height = height;
    }

    public String getParentId() {
        return parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public boolean isClosable() {
        return closable;
    }

    public void setClosable(boolean closable) {
        this.closable = closable;
    }
}
