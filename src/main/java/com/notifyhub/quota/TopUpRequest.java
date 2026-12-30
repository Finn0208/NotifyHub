package com.notifyhub.quota;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record TopUpRequest(@NotNull @Min(1) @Max(1_000_000) Long points, @Size(max = 200) String note) {

	/** 空白的備註視為未填，重送時才能正確比對內容。 */
	TopUpRequest {
		note = note == null || note.isBlank() ? null : note.strip();
	}

}
