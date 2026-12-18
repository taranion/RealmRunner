package org.prelle.realmrunner.mxp;

import org.prelle.mudevents.PipeEvent;

/**
 * The server defined or changed custom MXP elements
 * (<code>&lt;!ELEMENT&gt;</code>, <code>&lt;!ATTLIST&gt;</code>).
 *
 * @param dtd All definitions received so far, one per line
 */
public record MXPDefinitionsEvent(String dtd) implements PipeEvent {

}
