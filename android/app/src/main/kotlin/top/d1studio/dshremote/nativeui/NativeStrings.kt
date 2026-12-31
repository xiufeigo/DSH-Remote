package top.d1studio.dshremote.nativeui

import java.util.Locale

/**
 * Lightweight locale-aware UI copy matching official DeepSeek Harness 0.4.0-rc.1
 * (Chinese when device locale is `zh`, English otherwise).
 */
internal object NativeStrings {
	val isZh: Boolean
		get() = Locale.getDefault().language == "zh"

	private fun t(zh: String, en: String): String = if (isZh) zh else en

	val newSession get() = t("新会话", "New session")
	val workspaces get() = t("工作区", "Workspaces")
	val searchPlaceholder get() = t("搜索会话或工作区", "Search sessions or workspaces")
	val settings get() = t("设置", "Settings")
	val more get() = t("更多", "More")
	val refresh get() = t("刷新", "Refresh")
	val refreshing get() = t("刷新中…", "Refreshing…")
	val openWebView get() = t("在网页兼容视图中打开", "Open in WebView")
	val workspaceFiles get() = t("工作区文件", "Workspace files")
	val manageServers get() = t("管理服务器与连接", "Manage servers & connections")
	val switchServer get() = t("切换服务器", "Switch server")
	val collapseSidebar get() = t("收起侧边栏", "Collapse sidebar")
	val expandSidebar get() = t("展开侧边栏", "Expand sidebar")
	val openSidebar get() = t("打开侧边栏", "Open sidebar")
	val back get() = t("返回", "Back")
	val close get() = t("关闭", "Close")
	val retry get() = t("重试", "Retry")
	val checkAgain get() = t("重新检查", "Check again")
	val cancel get() = t("取消", "Cancel")
	val confirm get() = t("确认", "Confirm")
	val delete get() = t("删除", "Delete")
	val edit get() = t("编辑", "Edit")
	val save get() = t("保存", "Save")

	val heroTitle get() = t("探索未至之境", "Explore the unknown")
	val heroPreviewBadge get() = t("预览版", "Preview")
	val heroSelectWorkspace get() = t("选择工作区", "Select workspace")
	val heroComposerPlaceholder get() = t("发消息或创建任务，直接开始新会话", "Message or create a task to start")
	val composerPlaceholder get() = t("发消息或创建任务", "Message DeepSeek Harness")
	val composerReadOnly get() = t("刷新后可继续发送", "Refresh to continue writing")
	val composerWritesDisabled get() = t("当前服务器未开启写入", "Writes are disabled on this server")
	val sendMessage get() = t("发送消息", "Send message")
	val sending get() = t("发送中", "Sending")
	val stopTurn get() = t("停止", "Stop")
	val stopping get() = t("停止中", "Stopping")
	val attachFile get() = t("添加附件", "Attach file")
	val runningBadge get() = t("运行中", "Running")
	val offlineSnapshot get() = t("离线快照", "Offline snapshot")
	val actionRequired get() = t("需要处理", "Action required")
	val reconnecting get() = t("正在重连…", "Reconnecting…")
	val loadOlder get() = t("加载更早消息", "Load older messages")
	val loadingOlder get() = t("正在加载…", "Loading older…")
	val noMessagesYet get() = t("暂无消息", "No messages yet")
	val noMessagesBody get() = t("发送一条消息开始对话。", "Send a message to start the conversation.")
	val loadingSessions get() = t("正在加载会话…", "Loading sessions…")
	val loadingSessionsBody get() = t("正在连接服务器并读取会话列表。", "Connecting to the server and loading sessions.")
	val loadingConversation get() = t("正在加载对话…", "Loading conversation…")
	val loadingConversationBody get() = t("正在读取最新消息。", "Reading the latest messages from the server.")
	val sessionListUnavailable get() = t("无法加载会话列表", "Session list unavailable")
	val conversationUnavailable get() = t("无法加载对话", "Conversation unavailable")
	val conversationRetrying get() = t("暂时无法连接服务器，正在自动重连。你也可以立即重试。", "Reconnecting to the server. You can also retry now.")
	val refreshFailed get() = t("刷新失败", "Refresh failed")
	val noSessions get() = t("暂无会话", "No sessions yet")
	val noSessionsMatch get() = t("没有匹配的会话", "No matching sessions")
	val noSessionsBodyCached get() = t("本地缓存中没有会话，刷新以同步服务器。", "The last cached snapshot has no sessions. Refresh to sync with the server.")
	val noSessionsBodyCreate get() = t("点击「新会话」在远程工作区中开始对话。", "Use New session to start in a remote workspace.")
	val noSessionsBodyEmpty get() = t("服务器未返回任何会话。", "No sessions returned by the server.")
	val noSessionsMatchBody get() = t("换个标题、会话 ID 或工作区关键词试试。", "Try a different title, session id, or workspace.")
	val syncingControls get() = t("正在同步模型与权限…", "Syncing model & access…")
	val attachmentImage get() = t("[图片]", "[image]")
	val attachmentFile get() = t("[文件]", "[file]")
	val toolRead get() = t("读取", "Read")
	val toolEdit get() = t("编辑", "Edit")
	val toolSearch get() = t("搜索", "Search")
	val toolWeb get() = t("网页", "Web")
	val toolTodo get() = t("待办", "Todo")
	val toolGeneric get() = t("工具", "Tool")
	val statusRunning get() = t("运行中", "Running")
	val statusError get() = t("错误", "Error")
	val statusInterrupted get() = t("已中断", "Interrupted")
	val statusTruncated get() = t("已截断", "Truncated")
	val statusInterruptedTruncated get() = t("已中断 · 已截断", "Interrupted · truncated")
	val ungrouped get() = t("未分组", "Ungrouped")

	val selectModel get() = t("选择模型", "Select model")
	val selectPermission get() = t("选择权限模式", "Select permission")
	val approvalRequired get() = t("需要审批", "Approval required")
	val allowOnce get() = t("允许一次", "Allow once")
	val reject get() = t("拒绝", "Reject")
	val inputRequired get() = t("需要你的回复", "Input required")
	val planReview get() = t("计划审阅", "Plan review")
	val submit get() = t("提交", "Submit")
	val submitting get() = t("提交中…", "Submitting…")

	// Connection manager strings
	val connTitle get() = t("连接与服务器", "Servers & Connections")
	val connSubtitle get() = t("选择已保存的服务器，或添加直连地址与安全隧道配置。", "Select a saved server or add a direct URL / tunnel profile.")
	val connAddDirect get() = t("添加直连服务器", "Add direct server")
	val connEditDirect get() = t("编辑直连服务器", "Edit direct server")
	val connAddTunnel get() = t("添加隧道配置", "Add tunnel profile")
	val connEditTunnel get() = t("编辑隧道配置", "Edit tunnel profile")
	val connImportLink get() = t("粘贴导入链接", "Paste import link")
	val connEmpty get() = t("尚未配置服务器", "No servers configured")
	val connTunnelTag get() = t("隧道", "Tunnel")
	val connDirectTag get() = t("直连", "Direct")
	val connClearPin get() = t("清除证书指纹", "Reset cert pin")
	val connSignOut get() = t("重新登录", "Sign in again")
	val connConnecting get() = t("正在连接", "Connecting")
	val connCertTofuTitle get() = t("首次连接：信任此服务器？", "Trust this server certificate?")
	val connCertChangedTitle get() = t("服务器证书已变更！", "Server certificate changed!")
	val connCertTofuBody get() = t("该服务器使用自签证书。核对以下 SHA-256 指纹后，信任并继续。", "This server uses a self-signed certificate. Verify the SHA-256 fingerprint before trusting.")
	val connCertChangedBody get() = t("检测到证书指纹与上次信任的不一致，可能存在中间人风险。确认安全后再更新信任。", "The certificate fingerprint differs from the previously pinned value. Confirm before updating trust.")
	val connTrustAndContinue get() = t("信任并继续", "Trust and continue")
	val connUpdateTrust get() = t("仍要更新信任", "Update trust anyway")
	val connAuthTitle get() = t("验证此设备", "Authorize this device")
	val connAuthTabSecret get() = t("访客密钥 / Token", "Visitor key / Token")
	val connAuthTabPair get() = t("配对码", "Pairing code")
	val connAuthSecretPlaceholder get() = t("输入访客密钥或访问令牌", "Enter visitor key or access token")
	val connAuthPairPlaceholder get() = t("例如 XXXX-XXXX", "e.g. XXXX-XXXX")
	val connAuthSubmit get() = t("登录并连接", "Sign in & connect")
	val connImportTitle get() = t("导入隧道配置", "Import tunnel profile")
	val connImportConfirm get() = t("导入并连接", "Import & connect")
	val connImportPlaceholder get() = t("粘贴 dsh-remote://visitor?... 链接", "Paste dsh-remote://visitor?... link")
	val connServerName get() = t("名称（可选）", "Name (optional)")
	val connGatewayUrl get() = t("HTTPS 网关地址", "HTTPS gateway URL")
	val connVpsAddr get() = t("中转 VPS 地址", "Relay VPS address")
	val connVpsPort get() = t("控制端口", "Control port")
	val connTunnelName get() = t("隧道名", "Tunnel name")
	val connAuthToken get() = t("登录密钥", "Auth token")
	val connSecretKey get() = t("访客密钥", "Visitor secret key")
	val connConnectFailed get() = t("连接失败", "Connection failed")
	val connFailedUnknown get() = t("无法连接服务器，请检查网络或配置。", "Unable to connect. Check network or settings.")

	// Official 0.4 Model / Effort / Permission drill-down menus
	val modelMenuTitle get() = t("模型与推理等级", "Model & reasoning")
	val menuModel get() = t("模型", "Model")
	val menuEffort get() = t("推理等级", "Effort")
	val effortProviderDefault get() = t("默认", "Default")
	val searchModelsPlaceholder get() = t("搜索模型…", "Search models…")
	val noMatchingModels get() = t("没有匹配的模型", "No matching models.")
	val noModelsAvailable get() = t("暂无可用模型", "No models available.")
	val noEffortsAvailable get() = t("当前模型未提供推理等级", "This model provides no reasoning effort levels.")
	val providerAccount get() = t("DeepSeek 账号", "DeepSeek Account")
	val providerOfficial get() = t("DeepSeek 官方", "DeepSeek Official")
	val accessMode get() = t("访问模式", "Access mode")
	val presetReadOnly get() = t("仅可查看", "Read Only")
	val presetWorkspaceWrite get() = t("工作区内修改", "Workspace Write")
	val presetFullAccess get() = t("完全权限", "Full access")
	val presetAutoReview get() = t("自动", "Auto")
	val confirmFullAccessTitle get() = t("确认启用完全权限？", "Enable Full access?")
	val confirmFullAccessDesc get() = t(
		"启用完全权限后，智能体将减少确认步骤，并且可以直接执行更多操作，包括敏感操作、文件修改或外部命令。仅建议在你信任当前任务时使用。",
		"Full access reduces confirmation steps and lets the agent perform more actions directly, including sensitive operations, file changes, or external commands. Only use it when you trust the current task.",
	)
	val confirmFullAccessAck get() = t("我已了解风险，并愿意继续", "I understand the risks and want to continue")
	val confirmFullAccessBtn get() = t("启用完全权限", "Enable Full access")
	val confirmAutoTitle get() = t("确认启用自动权限（实验）？", "Enable Auto permission (experimental)?")
	val confirmAutoDesc get() = t(
		"开启自动模式后，模型发出的命令不会向你请求确认，而是先由独立的模型审查并自动拦截危险操作，通过的命令会直接执行。自动审查并非万无一失，仍可能漏掉危险操作。",
		"With Auto mode enabled, commands from the model run without asking for your confirmation. Instead, a separate model reviews them first and automatically blocks dangerous ones, while allowed commands run directly. Automated review isn't foolproof and can still miss unsafe actions.",
	)
	val confirmAutoCost get() = t(
		"使用与对话相同的模型会增加 30%–40% 的 token 花销",
		"Using the same model as the conversation adds 30–40% in token costs",
	)
	val confirmAutoAck get() = t("我已了解这些风险，并愿意继续", "I understand these risks and want to continue")
	val confirmAutoBtn get() = t("启用自动模式", "Enable Auto")
	val installDirTitle get() = t("建议在其他位置添加工作区", "Choose another location for this workspace")
	val installDirDesc get() = t(
		"所选文件夹位于 DSH 安装目录内。更新 DSH 时会替换整个安装目录，保存在其中的文件可能会丢失。",
		"This folder is inside the DSH installation directory. Updating DSH replaces that directory, so files saved there may be lost.",
	)
	val installDirProceed get() = t("仍要添加", "Add anyway")
	val changing get() = t("切换中…", "Changing…")
	val providerCatalogsUnavailable get() = t("个模型来源暂不可用", "provider catalogs unavailable")

	// New session & remote directory browser
	val newSessionWorkspace get() = t("新建会话工作区", "New session workspace")
	val remoteDirPlaceholder get() = t("远程目录路径，例如 /workspace/project", "Remote directory, e.g. /workspace/project")
	val browseDir get() = t("浏览", "Browse")
	val closeBrowser get() = t("收起浏览", "Close browser")
	val create get() = t("创建", "Create")
	val creating get() = t("创建中…", "Creating…")
	val remoteDirs get() = t("远程目录", "Remote directories")
	val homeDir get() = t("主目录", "Home")
	val showHidden get() = t("显示隐藏", "Show hidden")
	val hideHidden get() = t("隐藏点文件", "Hide hidden")
	val loadingDirs get() = t("正在读取远程目录…", "Loading remote directories…")
	val selectThisDir get() = t("选择此目录", "Select this directory")
	val noVisibleSubdirs get() = t("当前目录下无子文件夹", "No visible child directories")
	val dirResultsTruncated get() = t("目录结果已截断，仅显示部分项", "Directory results are truncated")

	// Host settings detail
	val hostSettings get() = t("宿主设置", "Host settings")
	val overview get() = t("概览", "Overview")
	val namespaceLabel get() = t("命名空间", "Namespace")
	val revisionLabel get() = t("版本", "Revision")
	val documentLabel get() = t("文档状态", "Document")
	val writable get() = t("可修改", "Writable")
	val readOnly get() = t("只读", "Read only")
	val editingLabel get() = t("编辑权限", "Editing")
	val enabled get() = t("已启用", "Enabled")
	val disabled get() = t("已禁用", "Disabled")
	val fields get() = t("配置项", "Fields")
	val overrideTag get() = t("已覆盖", "OVERRIDE")
	val secretWebManaged get() = t("请在插件网页中管理此密钥。", "Managed in the plugin Web UI.")
	val loadingSchema get() = t("正在读取宿主配置结构与当前值…", "Loading Host schema and values…")
	val noHostPageLoaded get() = t("尚未加载宿主设置页面。", "No Host settings page is loaded.")
	val onLabel get() = t("开", "ON")
	val offLabel get() = t("关", "OFF")
	val saving get() = t("保存中…", "Saving…")
	val fieldLimitReached get() = t("已达字段上限，其余配置项请在网页中查看。", "Field limit reached; omitted values require WebView.")

	val permissionLabel: (String) -> String = { value ->
		when (value) {
			"read-only" -> presetReadOnly
			"workspace-write" -> presetWorkspaceWrite
			"danger-full-access", "full-access" -> presetFullAccess
			"auto", "auto-review" -> presetAutoReview
			else -> value
		}
	}

	/** Official DeepSeek Harness 0.4.1-alpha.1 turn failure copy (`FAILURE_RULES`). */
	fun turnFailureCopy(errorCode: String?, errorMessage: String?): Pair<String, String?> {
		val code = errorCode?.trim().orEmpty()
		val detail = errorMessage?.trim()?.takeIf { it.isNotEmpty() }
		val (primary, showDiagnostic) = when (code) {
			"MISSING_CREDENTIAL" -> t("未配置模型 API 密钥，请在「设置 → 模型与 API 密钥」中配置后重试。", "Model API key is missing. Configure it in Settings → Models & API Keys and try again.") to false
			"INVALID_CREDENTIAL" -> t("模型 API 密钥无效，请在「设置 → 模型与 API 密钥」中重新填写后重试。", "Model API key is invalid. Re-enter it in Settings → Models & API Keys and try again.") to false
			"AUTH" -> t("模型服务鉴权失败，请检查 API 密钥与访问权限。", "Authentication failed. Check your API key and permissions.") to false
			"ACCOUNT_SIGN_IN_REQUIRED" -> t("未登录 DeepSeek 账号，或自定义接口地址指向了账号服务。请先登录账号，或在「设置 → 模型与 API 密钥」中检查服务商接口地址。", "Sign in to your DeepSeek account, or check whether a custom base URL points to the account service.") to false
			"ACCOUNT_TOKEN_INVALID" -> t("DeepSeek 账号登录已失效，请重新登录后再试。", "Your DeepSeek account session expired. Sign in again and retry.") to false
			"QUOTA" -> t("当前模型服务商余额或额度不足，请充值后重试。", "Provider quota exceeded. Top up your provider account and retry.") to false
			"ACCOUNT_QUOTA" -> t("DeepSeek 账号余额或额度不足，请前往充值后重试。", "DeepSeek account quota exceeded. Top up your account and retry.") to false
			"TRANSPORT" -> t("网络连接失败，请检查网络或代理设置后重试。", "Network request failed. Check your network connection and retry.") to true
			"TIMEOUT" -> t("模型请求超时，请稍后重试。", "Model request timed out. Try again later.") to true
			"STREAM_CLOSED" -> t("响应流意外中断，请重试。", "Response stream closed unexpectedly. Try again.") to false
			"RATE_LIMIT" -> t("请求过于频繁，请稍候片刻再试。", "Rate limit reached. Wait a moment and try again.") to true
			"SERVER" -> t("模型服务暂时异常，请稍后重试。", "Model service returned a server error. Try again later.") to true
			"EMPTY_RESPONSE" -> t("模型返回了空内容，请重试。", "Model returned an empty response. Try again.") to false
			"INVALID_TOOL_ARGUMENTS" -> t("模型生成的工具参数无效，请重试。", "Model produced invalid tool arguments. Try again.") to true
			"MALFORMED_RESPONSE", "INVALID_RESPONSE" -> t("无法解析模型服务响应，请重新发送或检查服务商接口地址。", "Unable to read the provider response. Resend or check the provider base URL.") to true
			"PI_AI_ERROR" -> t("模型服务商返回错误，请重新发送或切换模型。", "Provider returned an error. Resend or choose another model.") to true
			"NO_ADAPTER" -> t("当前模型服务商暂不可用，请切换其他模型。", "Selected provider is unavailable. Choose another model.") to false
			"UNKNOWN_MODEL" -> t("找不到所选模型，请重新选择模型。", "Selected model was not found. Choose another model.") to false
			"MODEL_UNSUPPORTED" -> t("当前部署不支持所选模型，请切换其他模型。", "Selected model is unsupported. Choose another model.") to false
			"CLIENT_UPGRADE_REQUIRED" -> t("需要升级 DeepSeek Harness 客户端后才能继续使用。", "Upgrade DeepSeek Harness to continue.") to true
			"UNSUPPORTED_REASONING_EFFORT" -> t("当前模型不支持所选推理强度，请调整后重试。", "Selected reasoning effort is unsupported by this model.") to false
			"INVALID_CONFIG" -> t("模型服务配置无效，请检查「设置 → 模型与 API 密钥」。", "Invalid model configuration. Check Settings → Models & API Keys.") to true
			"CONTEXT_WINDOW_EXCEEDED" -> t("对话上下文超出模型上限，请执行 /compact 压缩或新开会话。", "Context window exceeded. Run /compact or start a new session.") to true
			"MODEL_SWITCH_COMPACTION_FAILED" -> t("切换模型时压缩上下文失败，请切换到上下文更大的模型。", "Failed to compact context while switching models. Choose a larger model.") to true
			"CONTENT_REFUSED" -> t("请求内容被模型服务拒绝，请调整措辞后重试。", "Request was refused by the model. Edit your message and retry.") to true
			"UNSUPPORTED_CONTENT" -> t("当前模型不支持消息中的附件或内容类型，请切换模型。", "Selected model does not support this content type. Choose another model.") to true
			"FILES_API" -> t("附件处理失败，请重新发送消息。", "File processing failed. Resend the message.") to true
			else -> (detail ?: t("本轮执行失败（${code.ifEmpty { "未知错误" }}）", "Turn failed (${code.ifEmpty { "unknown" }})")) to false
		}
		val subtitle = if (showDiagnostic && detail != null && detail != primary) detail else null
		return primary to subtitle
	}
}
