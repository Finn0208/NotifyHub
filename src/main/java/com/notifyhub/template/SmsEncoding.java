package com.notifyhub.template;

public enum SmsEncoding {

	GSM7(160, 153), UCS2(70, 67);

	private final int singleLimit;

	private final int segmentLimit;

	SmsEncoding(int singleLimit, int segmentLimit) {
		this.singleLimit = singleLimit;
		this.segmentLimit = segmentLimit;
	}

	/** 不分段時的上限。 */
	int singleLimit() {
		return singleLimit;
	}

	/** 長簡訊每段的上限。 */
	int segmentLimit() {
		return segmentLimit;
	}

}
