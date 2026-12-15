package top.d1studio.dshremote;

/**
 * 一个主文档一次判定。HTTP 成功只表示连到了网关，只有官方界面实际渲染后才允许进入会话。
 * WebView 回调会交错到达，重定向或重载时更换实例，让上一份文档的异步探测结果失效。
 */
final class SessionPage {
	enum State { WAITING, INSETS_PENDING, READY, GATEWAY_LOGIN, HOST_LOGIN, FAILED, TIMEOUT }

	private final int limit;
	private final boolean switching;
	private int attempts;
	private boolean started;
	private State state = State.WAITING;

	SessionPage(boolean switching) {
		// 前台首次进入还要等大包和插件启动。后台切机沿用原来 40 次的让位预算。
		this.switching = switching;
		limit = switching ? 40 : 300;
	}

	State state() {
		return state;
	}

	boolean beginProbe() {
		if (started || !probing()) return false;
		started = true;
		return true;
	}

	boolean probing() {
		return state == State.WAITING || state == State.INSETS_PENDING;
	}

	State response(String path, int status) {
		if (status >= 500) state = State.FAILED;
		else if ("/__dsh_remote__/pair".equals(path) || "/__dsh_remote__/login".equals(path)) {
			state = State.GATEWAY_LOGIN;
		} else if (status == 401) state = State.HOST_LOGIN;
		else if (status >= 400) state = State.FAILED;
		return state;
	}

	State sample(String value) {
		if (!probing()) return state;
		// no-cache 大包尚在下载时不消耗首屏预算，另有从 loadUrl 开始的总超时。
		if (switching && "4".equals(value)) return state = State.WAITING;
		attempts++;
		if ("3".equals(value) || "\"3\"".equals(value)) state = State.HOST_LOGIN;
		else if ("1".equals(value) || "\"1\"".equals(value)) state = State.READY;
		else if ("2".equals(value) || "\"2\"".equals(value)) {
			// 只有最后一次仍看到真实界面，才可以降级忽略状态栏适配。
			state = attempts >= limit ? State.READY : State.INSETS_PENDING;
		} else state = attempts >= limit ? State.TIMEOUT : State.WAITING;
		return state;
	}

	/** 0 等待，1 已画好，2 只有让位尚未生效，3 宿主登录页，4 资源加载中。普通文本、空壳和注入的 hook 都不能证明就绪。 */
	static String probeJs(int top) {
		return "(function(){try{var b=document.body;if(!b)return 0;"
			+ "if(document.querySelector('dsh-device-pairing,#auth-card,form#token-form,form input[type=password]'))return 3;"
			+ "function visible(el){var r=el.getBoundingClientRect(),s=getComputedStyle(el);"
			+ "return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.opacity!=='0';}"
			+ "var slots=document.querySelectorAll('[data-slot=\"sidebar\"],[data-slot=\"main\"],"
			+ "[data-slot=\"conversation.header\"],[data-conversation-content]');"
			+ "var painted=false;for(var i=0;i<slots.length;i++){var el=slots[i];"
			+ "if(visible(el)&&((el.innerText||'').trim()||el.querySelector('textarea,[contenteditable=true],button'))){"
			+ "painted=true;break;}}"
			+ "if(!painted){var intro=(b.innerText||'').trim().slice(0,160);"
			+ "if(/^(?:dsh web authentication required|连接到此\\s*host|connect to this host)/i.test(intro))return 3;"
			+ "var editor=document.querySelector('main textarea,main [contenteditable=true]');"
			+ "if(!(window.__ModuleLoader__&&editor&&visible(editor)))return document.readyState&&document.readyState!=='complete'?4:0;}"
			+ "var want=" + top + ";if(want<0)return 1;if(want===0)return 2;"
			+ "var got=parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--dshr-inset-top'));"
			+ "if(!(got>=want-0.5))return 2;"
			+ "function pad(el){return el?(parseFloat(getComputedStyle(el).paddingTop)||0):0;}"
			+ "var frame=document.querySelector('[data-dshr-frame]');"
			+ "if(frame&&pad(frame)+0.5>=want)return 1;"
			+ "for(var j=0;j<slots.length;j++){var host=slots[j].parentElement;if(host&&pad(host)+0.5>=want)return 1;}"
			+ "var cols=document.querySelectorAll('[data-dshr-sidebar-col],[data-dshr-main-col]');"
			+ "for(var k=0;k<cols.length;k++){if(pad(cols[k])+0.5>=want)return 1;}"
			+ "if(pad(b)+0.5>=want)return 1;"
			+ "return 2;}catch(e){return 0;}})()";
	}
}
