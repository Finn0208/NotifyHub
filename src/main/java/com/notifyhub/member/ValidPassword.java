package com.notifyhub.member;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * 新密碼的規則，不可為 null。bcrypt 只接受 72 bytes，超過時會丟出例外，因此要先檢查。
 * 全為空白的密碼會被登入的 {@code @NotBlank} 拒絕，因此不可設定；密碼前後的空白則保留。
 */
@Target({ ElementType.FIELD, ElementType.PARAMETER })
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidPassword.Validator.class)
@interface ValidPassword {

	int MIN_CHARACTERS = 12;

	int MAX_BYTES = 72;

	String message() default "密碼至少 12 個字元，不可全為空白，且 UTF-8 編碼不可超過 72 bytes";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	class Validator implements ConstraintValidator<ValidPassword, String> {

		@Override
		public boolean isValid(String password, ConstraintValidatorContext context) {
			return password != null && !password.isBlank()
					&& password.codePointCount(0, password.length()) >= MIN_CHARACTERS
					&& password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
		}

	}

}
