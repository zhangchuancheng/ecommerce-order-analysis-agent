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

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderCalendarWindowTest {

	@Test
	void wholeDayHandlesLeapDayAndMonthRollover() {
		var window = OrderCalendarWindow.from("2024 年 2 月 29 日当天的成交额").orElseThrow();
		assertEquals(LocalDate.of(2024, 2, 29), window.start());
		assertEquals(LocalDate.of(2024, 3, 1), window.endExclusive());
	}

	@Test
	void wholeMonthCanEndInAnotherYear() {
		var window = OrderCalendarWindow.from("统计2025年12月已完成订单").orElseThrow();
		assertEquals(LocalDate.of(2025, 12, 1), window.start());
		assertEquals(LocalDate.of(2026, 1, 1), window.endExclusive());
	}

	@Test
	void leavesOpenEndedOrMultiplePeriodsToTheNormalPlanner() {
		for (String question : List.of("截至2025年6月的销售额", "2025年6月5日之后的成交额", "2025年6月至7月",
				"2025年6月5日至8日", "比较2025年6月和2025年7月", "2025年6月的同比增长", "2025年13月",
				"2025年2月29日", "哪个商品销量最高")) {
			assertTrue(OrderCalendarWindow.from(question).isEmpty(), question);
		}
	}

}
