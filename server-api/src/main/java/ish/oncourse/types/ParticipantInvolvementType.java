/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */
package ish.oncourse.types;

import ish.common.util.DisplayableExtendedEnumeration;
import ish.oncourse.API;

/**
 * The role a third-party delivery partner has in the training: delivery, assessment or both.
 * Reported to STARS as the participant involvement type of a third party service provider.
 */
@API
public enum ParticipantInvolvementType implements DisplayableExtendedEnumeration<Integer> {

	/**
	 * Database value: 1
	 * The partner delivers the training
	 */
	@API
	TRAINING(1, "Training"),

	/**
	 * Database value: 2
	 * The partner assesses the students
	 */
	@API
	ASSESSMENT(2, "Assessment"),

	/**
	 * Database value: 3
	 * The partner delivers the training and assesses the students
	 */
	@API
	TRAINING_AND_ASSESSMENT(3, "Training and assessment");

	private int value;
	private String displayName;

	ParticipantInvolvementType(int value, String displayName) {
		this.value = value;
		this.displayName = displayName;
	}

	@Override
	public String getDisplayName() {
		return displayName;
	}

	@Override
	public Integer getDatabaseValue() {
		return value;
	}
}
