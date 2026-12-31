package com.notifyhub.report;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

record DailyStats(LocalDate date, @JsonUnwrapped MessageStats stats) {
}
