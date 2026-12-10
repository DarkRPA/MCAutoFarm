package dev.eryos.saoautofarm.catalog;

public enum EntityKind {
	MOB, RESOURCE, NPC, IGNORE;

	public boolean farmable() {
		return this == MOB || this == RESOURCE;
	}
}
