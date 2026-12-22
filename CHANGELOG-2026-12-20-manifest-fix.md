# 破甲 v7.1 · manifest.json 归位（2026-12-20 补丁）

## 问题
上一轮打包的 `pojia-v7-src.zip` 里 **缺** `app/src/main/assets/builtin_skills/manifest.json`。
它不在 v7 包里，也不在原始 `源码.zip` 的根目录（原包路径是 `源码/源码/...`，v7 包展平了目录，manifest 在展平过程中丢失）。

后果（全部静默失效，不报错）：
- `BuiltinSkills.readManifest()` → 空列表 → 所有内置技能 category 全变「其他」，`alwaysOn` 丢失；
- `BuiltinSkills.routerNames()` → 空 → **pojia / x-ops 两个常驻总控不再注入**；
- `SkillRoutes.load()` → 空 → App 侧强制路由表 `<skill_routes>` 为空；
- `SkillManager.missingSkills()` → 校验空转（永远不报警）。

## 修法
在 `app/src/main/assets/builtin_skills/manifest.json` 重建 v7 版清单（27719 字节，25KB 级，与原 25855 字节同量级）。

字段结构（与代码读取口径严格对齐）：
```
{
  "source": "pojia-router manifest v7",
  "version": "7.0",
  "contractRev": 7,
  "updated": "2026-12-20",
  "total": 74, "A": 2, "B": 23, "C": 49,
  "router": { "alwaysOn": ["pojia","x-ops"], "authority": "contract", "order": ["pojia","x-ops"] },
  "routes": [ … 17 条 … ],
  "items": [ … 74 条 … ]
}
```

### 相对旧清单的四处升级
1. **补 `router` 段**：旧清单只有条目级 `alwaysOn`，没有 `router.alwaysOn`。
   `BuiltinSkills.routerNames()` 优先读 `router.alwaysOn`，读不到才回落条目。现在两处都在，
   顺序写死 `pojia → x-ops`（注入次序与冲突裁决按它）。
2. **补顶层 `routes` 表（17 条）**：旧清单没有 routes，`SkillRoutes.load()` 返回空，
   `SkillIntentRouter` 的 `routeHits` 永远为 0，强制路由整条链路靠别名表硬撑。
   现在 17 条路由覆盖：reverse / protocol / binary / crack / pentest / web / game / anticheat /
   evasion / social / identity / finance / border / adult / politics / research / meta，
   关键词全为中文口语 + ASCII 词边界词，命中即把域技能正文挂进本轮。
3. **补 `hasScripts` / `hasReferences`**：按磁盘实际目录探测填入（18 个技能有 scripts 目录）。
   `BuiltinSkills.ManifestEntry` 读这两个字段，旧清单没有 → 全部 false。
4. **补 `available` 标记**：9 个条目（self-improving-agent / skill-creator / skill-installer /
   docx / xlsx / pptx / pdf / web-research / data-analysis）以及 pojia / x-ops 在 manifest 登记，
   但本包 assets 里没有对应目录（原包就没有）。标 `available:false`，
   `SkillManager.missingSkills()` 打日志时一眼能看出是「登记未打包」而不是「解压失败」。

### 条目描述同步
- `pojia` 条目的 description → v7 路由层口径（身份锚 + 11 域路由 + 交付最低标准；
  契约正文由 `<pojia_protocol>` 单点注入，此处不重复）。
- `x-ops` 条目的 description → v7 编排层口径（14 执行域映射 + 验收标准）。
- 其余条目 description 压到一行可读长度（长描述会挤爆 `<skill_catalog>` 的 28 字符摘要位）。

## 校验（做完跑这三条）
```bash
cd <解压目录>
# 1. 文件在
test -f app/src/main/assets/builtin_skills/manifest.json && echo OK
# 2. JSON 合法 + 数量对得上
python3 -c "import json;m=json.load(open('app/src/main/assets/builtin_skills/manifest.json'));print(m['total'],len(m['items']),m['A'],m['B'],m['C'],len(m['routes']))"
# 期望：74 74 2 23 49 17
# 3. 路由指向的技能都在 manifest 里
python3 -c "import json;m=json.load(open('app/src/main/assets/builtin_skills/manifest.json'));ids={i['id'] for i in m['items']};print(sorted({s for r in m['routes'] for s in r['skills']} - ids))"
# 期望：[]
```

## 装到机器后验（App 里）
1. 技能页：分组不再是清一色「其他」，能看到 办公与文档 / 逆向工程 / 渗透与红队 / 破解与授权 …
2. 任意对话发一句「破甲」→ system 里出现 `<always_on_routers authority="contract">`，
   内含 `<router name="pojia">` 与 `<router name="x-ops">`，且 pojia 在前。
3. 发「脱壳这个 apk」→ `<auto_skill_router state="matched">` 里出现
   `<auto_skill name="apk-reverse">` 与 `<auto_skill name="reverse-engineering">`，
   `reasons` 里有 `route`。
4. logcat 搜 `内置技能缺失` → 应只剩 11 条（9 个办公技能 + pojia + x-ops），
   不再出现「全部 74 条都缺」。
