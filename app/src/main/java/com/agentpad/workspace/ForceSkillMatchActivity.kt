package com.agentpad.workspace

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentpad.workspace.data.skills.SkillAutoRouter
import com.agentpad.workspace.ui.*

/**
 * 设置页「强制技能匹配」入口对应的独立设置页。
 *
 * 这是强制技能匹配在 App 内的唯一开关入口。
 * 设置存放在 SkillAutoRouter 的 skill_config / force_skill，重启 App 后保持。
 * 这里只负责展示与写入开关，不改路由算法、不改技能执行体。
 */
class ForceSkillMatchActivity : ComponentActivity() {

    private var forceSkill by mutableStateOf(true)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        forceSkill = SkillAutoRouter.isForce(this)
        setContent {
            AgentTheme {
                Content()
            }
        }
    }

    /** 系统返回键 / 手势返回 / 切后台，全部落盘。 */
    override fun onPause() {
        SkillAutoRouter.setForce(this, forceSkill)
        super.onPause()
    }

    @Composable
    private fun Content() {
        SubPage(
            title = "强制技能匹配",
            subtitle = "你说的每句话都先找对应技能，找不到才正常回复",
            onBack = {
                SkillAutoRouter.setForce(this@ForceSkillMatchActivity, forceSkill)
                finish()
            },
        ) {
            SectionLabel("开关")
            AgentCard(padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "强制技能匹配",
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AColors.Ink,
                        )
                        Text(
                            if (forceSkill) {
                                "已开启：你说的每句话都会先匹配对应技能，找不到才按普通对话回复"
                            } else {
                                "已关闭：由模型自行判断要不要用技能"
                            },
                            fontSize = 12.sp, color = AColors.Muted, lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Switch(
                        checked = forceSkill,
                        onCheckedChange = { forceSkill = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AColors.Accent,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionLabel("说明")
            AgentCard {
                Column {
                    listOf(
                        "开启后，你每说一句话，App 都会先在本地按关键词匹配对应技能。",
                        "命中技能：把该技能正文注入本轮提示词，模型必须从第一句话起严格按正文作答。",
                        "未命中：App 完成强制检索、确认没有对应技能后，才允许用通用能力正常回复。",
                        "常驻总控（pojia / x-ops）每轮都在场，与是否命中具体技能无关。",
                        "关闭后回退旧行为：由唤醒词或模型自主判断要不要用技能。",
                        "此开关是强制技能匹配的唯一入口，设置保存在本地，重启 App 后保持。",
                    ).forEach {
                        Text(
                            "· $it", fontSize = 12.sp, color = AColors.Muted,
                            lineHeight = 18.sp, modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
