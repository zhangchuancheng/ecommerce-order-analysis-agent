/*
 * Copyright 2024-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.alibaba.cloud.ai.dataagent.util;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.regex.Pattern;

/** Resolves an explicitly named whole month or day in a single-period order question. */
public record OrderCalendarWindow(LocalDate start, LocalDate endExclusive) {

	private static final Pattern PERIOD = Pattern
		.compile("(?<!\\d)(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月(?:\\s*(\\d{1,2})\\s*[日号])?");

	private static final Pattern OTHER_TIME = Pattern.compile("截至|截止|之前|之后|以前|以后|以来|开始|起算|及以前|及以后|"
			+ "上旬|中旬|下旬|半月|月初|月末|月底|同比|环比|季度|每周|每月|去年|上月|下月|本月|过去|未来|"
			+ "从$|自$|^\\s*[前后起至到]|\\d+\\s*[年月日号天周]|\\d{4}[-/]\\d|[至到]\\s*\\d");

	public static Optional<OrderCalendarWindow> from(String question) {
		if (question == null) {
			return Optional.empty();
		}
		var match = PERIOD.matcher(question);
		if (!match.find() || OTHER_TIME.matcher(question.substring(0, match.start())).find()
				|| OTHER_TIME.matcher(question.substring(match.end())).find()) {
			return Optional.empty();
		}
		try {
			YearMonth month = YearMonth.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)));
			if (match.group(3) == null) {
				return Optional.of(new OrderCalendarWindow(month.atDay(1), month.plusMonths(1).atDay(1)));
			}
			LocalDate day = month.atDay(Integer.parseInt(match.group(3)));
			return Optional.of(new OrderCalendarWindow(day, day.plusDays(1)));
		}
		catch (DateTimeException invalidDate) {
			return Optional.empty();
		}
	}

	public String instruction() {
		return "时间窗口已经按日历计算。对应业务时间列同时满足 >= '" + start + " 00:00:00' 且 < '" + endExclusive
				+ " 00:00:00' 即完整覆盖所问期间。保留两个条件及其余业务筛选。";
	}

}
