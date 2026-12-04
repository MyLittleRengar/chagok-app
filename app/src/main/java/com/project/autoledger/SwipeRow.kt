package com.project.autoledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

/** 왼쪽으로 밀면 삭제, 오른쪽으로 밀면 카테고리 선택 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeTxRow(
    tx: TxEntity,
    cat: CatEntity?,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onCategory: () -> Unit
) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                SwipeToDismissBoxValue.EndToStart -> { onDelete(); true }
                SwipeToDismissBoxValue.StartToEnd -> { onCategory(); false }
                else -> false
            }
        }
    )
    val primary = MaterialTheme.colorScheme.primary

    SwipeToDismissBox(
        state = state,
        modifier = Modifier.semantics {
            customActions = buildList {
                add(CustomAccessibilityAction("삭제") { onDelete(); true })
                if (tx.type != "transfer") add(CustomAccessibilityAction("분류 바꾸기") { onCategory(); true })
            }
        },
        enableDismissFromStartToEnd = tx.type != "transfer",
        backgroundContent = {
            val dir = state.dismissDirection
            val del = dir == SwipeToDismissBoxValue.EndToStart
            val cate = dir == SwipeToDismissBoxValue.StartToEnd
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                    .background(if (del) Color(0xFFEF4444) else if (cate) primary else Color.Transparent)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (del) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                if (del) Text("삭제", color = Color.White, fontWeight = FontWeight.Bold)
                if (cate) Text("분류", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    ) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
            TxRow(tx, cat, onClick = onClick)
        }
    }
}

@Composable
fun CategoryPickDialog(
    tx: TxEntity,
    cats: List<CatEntity>,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val list = cats.filter { (tx.type == "income") == (it.kind == "income") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("카테고리 선택") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "${tx.merchant} ${won(tx.amount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                (listOf<CatEntity?>(null) + list).forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(c?.id) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (c == null) "🏷️" else emojiOf(c.name), modifier = Modifier.width(32.dp))
                        Text(
                            c?.name ?: "미분류",
                            fontWeight = if (tx.categoryId == c?.id) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}