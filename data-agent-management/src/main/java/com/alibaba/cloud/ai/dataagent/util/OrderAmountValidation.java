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

import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLExpr;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.ast.expr.SQLAggregateExpr;
import com.alibaba.druid.sql.ast.expr.SQLIdentifierExpr;
import com.alibaba.druid.sql.ast.expr.SQLPropertyExpr;
import com.alibaba.druid.sql.ast.expr.SQLQueryExpr;
import com.alibaba.druid.sql.ast.statement.SQLExprTableSource;
import com.alibaba.druid.sql.ast.statement.SQLJoinTableSource;
import com.alibaba.druid.sql.ast.statement.SQLSelectQueryBlock;
import com.alibaba.druid.sql.ast.statement.SQLSelectStatement;
import com.alibaba.druid.sql.ast.statement.SQLTableSource;
import com.alibaba.druid.sql.visitor.SQLASTVisitorAdapter;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Detects an ungrouped order-total sum over a direct join to order items in the demo schema. */
final class OrderAmountValidation {

	private OrderAmountValidation() {
	}

	static boolean expandsOrderAmounts(SQLStatement statement) {
		if (!(statement instanceof SQLSelectStatement select) || select.getSelect().getWithSubQuery() != null
				|| !(select.getSelect().getQuery() instanceof SQLSelectQueryBlock block) || block.getGroupBy() != null) {
			return false;
		}
		Set<String> orderNames = new HashSet<>();
		boolean includesItems = collectDirectTables(block.getFrom(), orderNames);
		if (!includesItems || orderNames.isEmpty()) {
			return false;
		}

		class AmountVisitor extends SQLASTVisitorAdapter {
			private boolean found;

			@Override
			public boolean visit(SQLQueryExpr nested) {
				return false;
			}

			@Override
			public boolean visit(SQLAggregateExpr aggregate) {
				if ("SUM".equalsIgnoreCase(aggregate.getMethodName()) && aggregate.getArguments().size() == 1) {
					SQLExpr value = aggregate.getArguments().get(0);
					if (value instanceof SQLIdentifierExpr field) {
						found |= "total_amount".equals(normalize(field.getName()));
					}
					else if (value instanceof SQLPropertyExpr field) {
						found |= "total_amount".equals(normalize(field.getName()))
								&& orderNames.contains(normalize(field.getOwnerName()));
					}
				}
				return !found;
			}
		}
		AmountVisitor visitor = new AmountVisitor();
		block.getSelectList().forEach(item -> item.getExpr().accept(visitor));
		return visitor.found;
	}

	// Derived tables have their own row grain. Inspect only the physical tables in this FROM clause.
	private static boolean collectDirectTables(SQLTableSource source, Set<String> orderNames) {
		if (source instanceof SQLJoinTableSource join) {
			boolean leftIncludesItems = collectDirectTables(join.getLeft(), orderNames);
			boolean rightIncludesItems = collectDirectTables(join.getRight(), orderNames);
			return leftIncludesItems || rightIncludesItems;
		}
		if (source instanceof SQLExprTableSource table) {
			String name = normalize(table.getTableName());
			if ("orders".equals(name)) {
				orderNames.add(normalize(table.getAlias() == null ? name : table.getAlias()));
			}
			return "order_items".equals(name);
		}
		return false;
	}

	private static String normalize(String name) {
		return name == null ? "" : SQLUtils.normalize(name).toLowerCase(Locale.ROOT);
	}

}
