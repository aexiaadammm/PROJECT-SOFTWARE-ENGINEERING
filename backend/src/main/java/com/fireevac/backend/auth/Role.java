package com.fireevac.backend.auth;

/** Rolurile din aplicație. În Spring Security devin autoritățile ROLE_OCCUPANT, ROLE_FIREFIGHTER, ROLE_ADMIN. */
public enum Role {

	/** Om aflat în clădire: vede ruta și alertele; intră fără cont. */
	OCCUPANT("Ocupant", false),
	/** Pompier: dispeceratul (camere cu oameni, ruta de intrare). Intră cu cod. */
	FIREFIGHTER("Pompier", true),
	/** Administrator: simularea incendiului, importul planurilor, incidentele. Intră cu cod. */
	ADMIN("Administrator", true);

	private final String label;
	private final boolean needsCode;

	Role(String label, boolean needsCode) {
		this.label = label;
		this.needsCode = needsCode;
	}

	public String label() {
		return label;
	}

	public boolean needsCode() {
		return needsCode;
	}

	public String authority() {
		return "ROLE_" + name();
	}

}
