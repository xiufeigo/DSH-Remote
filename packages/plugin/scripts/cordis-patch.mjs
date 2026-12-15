/**
 * 仓库安装命令可在没有 node_modules 的环境下直接运行。只编辑 Cordis 的块式
 * 操作列表，按原行切片，保留 BOM、换行、注释和不相关的配置。无法确认节点
 * 边界（流式 insert、别名、跨行 ID 等）时中止预检。
 */
function invalid(row) {
	throw new Error(`cordis.patch.yml 第 ${row.index + 1} 行无法安全识别，请检查块式 insert 列表`);
}

const isDash = (source) => /^-(?: +|$)/.test(source);
const withoutComment = (source) => source.replace(/(?:^|\s+)#.*$/, "").trimEnd();

// 返回每个列表项的映射行。把 "- id: ..." 的第一行调整到与后续字段相同的缩进。
function sequence(rows) {
	const items = [];
	for (const row of rows) {
		if (row.indent === rows[0].indent) {
			const dash = /^-( +|$)/.exec(row.source);
			if (!dash) invalid(row);
			const item = { rows: [row], fields: [] };
			items.push(item);
			const source = row.source.slice(dash[0].length);
			if (source && !source.startsWith("#")) {
				item.fields.push({ ...row, indent: row.indent + dash[0].length, source });
			}
		} else {
			if (row.indent < rows[0].indent) invalid(row);
			items.at(-1).rows.push(row);
			items.at(-1).fields.push(row);
		}
	}
	return items;
}

// 只检查当前映射层。config.id、字符串中的 id 和其他操作中的 id 不能命中。
function mapping(item) {
	const fields = new Map();
	let current;
	if (item.fields.length === 0) invalid(item.rows[0]);
	for (const row of item.fields) {
		const depth = row.indent - item.fields[0].indent;
		if (depth < 0) invalid(row);
		if (depth > 0 || isDash(row.source)) {
			if (!current) invalid(row);
			current.children.push(row);
			continue;
		}
		const match = /^(?:([\w.-]+)|'([\w.-]+)'|"([\w.-]+)") *:(?:\s+(.*)|$)/.exec(row.source);
		if (!match) invalid(row);
		const key = match[1] ?? match[2] ?? match[3];
		if (fields.has(key)) invalid(row);
		current = { row, value: match[4] ?? "", children: [] };
		fields.set(key, current);
	}
	return fields;
}

function itemId(item) {
	const id = mapping(item).get("id");
	if (!id) return undefined;
	if (id.children.length) invalid(id.row);
	const { value, row } = id;
	const single = /^'((?:[^']|'')*)'(?:\s+#.*)?$/.exec(value);
	if (single) return single[1].replaceAll("''", "'");
	const double = /^("(?:[^"\\]|\\.)*")(?:\s+#.*)?$/.exec(value);
	if (double) {
		try { return JSON.parse(double[1]); } catch { invalid(row); }
	}
	const plain = withoutComment(value);
	if (!plain || "'\"!&*|>{[".includes(plain[0])) invalid(row);
	return plain;
}

export function inspectPatch(text, plugin) {
	const bom = text.startsWith("\uFEFF") ? "\uFEFF" : "";
	const lines = text.slice(bom.length).match(/[^\n]*\n|[^\n]+$/g) ?? [];
	const rows = [];
	for (const [index, line] of lines.entries()) {
		if (/^ *(?:#|$)/.test(line.trimEnd())) continue;
		const source = line.trimEnd().trimStart();
		const indent = line.length - line.trimStart().length;
		if (line.slice(0, indent).includes("\t") || /\r(?!\n)/.test(line)) invalid({ index });
		rows.push({ index, source, indent });
	}
	if (rows.length && withoutComment(rows[0].source) === "---") rows.shift();
	const end = rows.length && withoutComment(rows.at(-1).source) === "..." ? rows.pop().index : lines.length;
	const empty = rows.length === 1 && /^\[ *\]$/.test(withoutComment(rows[0].source)) ? rows.pop() : null;
	const remove = new Set();
	for (const operation of sequence(rows)) {
		const fields = mapping(operation);
		const insert = fields.get("insert");
		if (!insert) continue;
		const value = withoutComment(insert.value);
		if (/^\[ *\]$/.test(value) && !insert.children.length) continue;
		if (value || !insert.children.length) invalid(insert.row);
		const items = sequence(insert.children);
		const ours = items.filter((item) => itemId(item) === plugin);
		if (!ours.length) continue;
		if (ours.length === items.length) {
			// 一个操作还含别的指令时，不能通过删除父节点来猜测剩下的语义。
			if (fields.size !== 1) invalid(insert.row);
			for (const row of operation.rows) remove.add(row.index);
		} else {
			for (const item of ours) for (const row of item.rows) remove.add(row.index);
		}
	}
	if (remove.size) {
		const uninstalled = bom + lines.filter((_, index) => !remove.has(index)).join("");
		return { present: true, installed: text, uninstalled };
	}

	const eol = text.match(/\r?\n/)?.[0] ?? "\n";
	const indent = " ".repeat(rows[0]?.indent ?? empty?.indent ?? 0);
	const block = ["- insert:", `    - id: ${plugin}`, `      name: ${plugin}`].map((s) => indent + s + eol).join("");
	if (empty) {
		const comment = lines[empty.index].replace(/\[ *\]/, "");
		lines[empty.index] = comment.trim() ? comment : "";
	}
	const prefix = lines.slice(0, end).join("");
	const separator = prefix && !prefix.endsWith("\n") ? eol : "";
	const installed = bom + prefix + separator + block + lines.slice(end).join("");
	return { present: false, installed, uninstalled: text };
}
