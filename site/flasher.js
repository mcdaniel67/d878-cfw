// D878 CFW web flasher: patches the user's own AnyTone vendor firmware in the browser and flashes it
// over Web Serial. Protocols ported from anytone878_kitchen tools/flash.py, tools/selfflash.py and
// tools/radio.py (debug channel D0/D2, self-flash "SF", bootloader UPDATE/01/18). No vendor bytes are
// ever served from here: patchsets.json holds only the bytes the kitchen build changed or appended.

const APP = 0x08004000, FL_HI = 0x080F5000, BLOCK = 0x1000, MOD_AREA = 0x080E7800;
const USB = { usbVendorId: 0x28e9, usbProductId: 0x018a };

// ------------------------------------------------------------------------------------------ utils

export const hex = (b) => [...b].map((x) => x.toString(16).padStart(2, "0")).join("");
const le32 = (b, o) => (b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24)) >>> 0;
const put32 = (v) => [v & 0xff, (v >>> 8) & 0xff, (v >>> 16) & 0xff, (v >>> 24) & 0xff];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
export async function sha256(buf) {
	return hex(new Uint8Array(await crypto.subtle.digest("SHA-256", buf)));
}

const CRC_TABLE = (() => {
	const t = new Uint32Array(256);
	for (let n = 0; n < 256; n++) {
		let c = n;
		for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
		t[n] = c >>> 0;
	}
	return t;
})();
function crc32(b) {
	let c = 0xffffffff;
	for (let i = 0; i < b.length; i++) c = CRC_TABLE[(c ^ b[i]) & 0xff] ^ (c >>> 8);
	return (c ^ 0xffffffff) >>> 0;
}

// Minimal zip reader (stored + deflate) via DecompressionStream: the vendor package is a zip.
export async function unzip(file) {
	const buf = new Uint8Array(await file.arrayBuffer());
	const dv = new DataView(buf.buffer);
	let eocd = buf.length - 22;
	while (eocd >= 0 && dv.getUint32(eocd, true) !== 0x06054b50) eocd--;
	if (eocd < 0) throw new Error("not a zip file");
	const n = dv.getUint16(eocd + 10, true);
	let p = dv.getUint32(eocd + 16, true);
	const out = {};
	for (let i = 0; i < n; i++) {
		const method = dv.getUint16(p + 10, true), csize = dv.getUint32(p + 20, true);
		const nlen = dv.getUint16(p + 28, true), xlen = dv.getUint16(p + 30, true), clen = dv.getUint16(p + 32, true);
		const lho = dv.getUint32(p + 42, true);
		const name = new TextDecoder().decode(buf.subarray(p + 46, p + 46 + nlen));
		p += 46 + nlen + xlen + clen;
		const lnl = dv.getUint16(lho + 26, true), lxl = dv.getUint16(lho + 28, true);
		const data = buf.subarray(lho + 30 + lnl + lxl, lho + 30 + lnl + lxl + csize);
		if (!/\.(cdd|cdi|spi)$/i.test(name)) continue;
		if (method === 0) out[name] = data;
		else if (method === 8) {
			const s = new Blob([data]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
			out[name] = new Uint8Array(await new Response(s).arrayBuffer());
		}
	}
	return out;
}

// ------------------------------------------------------------------------------ build the image

/** From {path: bytes} (zip entries or picked files): the radio firmware .CDD that matches a patch set
 * (vendor zips also carry BT-board and icon .CDD files) and the .spi with the same name. */
export async function pickFirmware(patchsets, entries) {
	const known = new Set(patchsets.sets.map((s) => s.vendor.sha256));
	for (const [name, data] of Object.entries(entries)) {
		if (!/\.cdd$/i.test(name) || !known.has(await sha256(data))) continue;
		const stem = name.replace(/\.cdd$/i, "").toLowerCase();
		const spiName = Object.keys(entries).find((n) => n.toLowerCase() === stem + ".spi" ||
			(/\.spi$/i.test(n) && n.split("/").pop().toLowerCase() === stem.split("/").pop() + ".spi"));
		return { cdd: data, spi: spiName ? entries[spiName] : null };
	}
	return null;
}

// Radio code: 8 characters (Crockford base32: no I L O U), 40 bits. The firmware checks a 16-byte key,
// = the first 16 bytes of SHA-256("kerchunk:" + code) (the project's old name, kept so existing codes
// stay valid); the app derives it the same way.
const CODE_ABC = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
export function newCode() {
	return [...crypto.getRandomValues(new Uint8Array(8))].map((b) => CODE_ABC[b & 31]).join("");
}
export function normCode(s) {
	const c = s.toUpperCase().replace(/[^0-9A-Z]/g, "").replace(/O/g, "0").replace(/[IL]/g, "1");
	return c.length === 8 && [...c].every((ch) => CODE_ABC.includes(ch)) ? c : null;
}
export const showCode = (c) => c.slice(0, 4) + "-" + c.slice(4);
export async function codeKey(code) {
	const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("kerchunk:" + code));
	return new Uint8Array(d).subarray(0, 16);
}

/** The mods every set carries (buttonless updates need selfflash) and the ones the page lets you pick. */
export const REQUIRED_MODS = ["selfflash"];

/** cdd: the vendor .CDD; mods: the optional mods wanted (any order). Returns {set, image, key, code}
 * or throws. A set without tnc has no radio key (key and code come back null). */
export async function buildImage(patchsets, cdd, code, mods) {
	const h = await sha256(cdd);
	const want = new Set([...REQUIRED_MODS, ...mods]);
	const forModel = patchsets.sets.filter((s) => s.vendor.sha256 === h);
	if (!forModel.length) throw new Error("This isn't a supported vendor file (need the official AT-D878UV or D878UVII V4.00 .CDD, unmodified).");
	const set = forModel.find((s) => s.mods.length === want.size && s.mods.every((m) => want.has(m)));
	if (!set) throw new Error(`There's no build with exactly ${[...want].join(", ")}.`);
	const img = new Uint8Array(set.image.size).fill(0);
	img.set(cdd);
	for (const p of set.patches) {
		const d = Uint8Array.from(atob(p.data), (c) => c.charCodeAt(0));
		img.set(d, p.offset);
	}
	if ((await sha256(img)) !== set.image.sha256_with_placeholder_key) throw new Error("patched image check failed");
	let key = null;
	if (set.key_offset != null) {             // null: a local test build that already carries its key
		code = code ?? newCode();
		key = await codeKey(code);
		img.set(key, set.key_offset);
	}
	for (let i = FL_HI - APP; i < img.length; i++) if (img[i] !== 0xff) throw new Error("image tail isn't blank");
	return { set, image: img, key, code: key ? code : null };
}

// ---------------------------------------------------------------------------------- serial port

class Port {
	constructor(port) {
		this.port = port;
		this.buf = [];
		this.reader = null;
		this.waiter = null;            // resolves a pending read() the moment bytes arrive (no polling)
	}
	async open() {
		// bufferSize is Chrome's write ring too (default 255 B). A write straddling its wrap point goes
		// out as two USB transfers, and the radio drops a packet split across transfers: with 255 B that
		// was 1 in ~32 debug peeks and 1 in ~7 bootloader packets. 4 MB: the whole upload never wraps.
		await this.port.open({ baudRate: 115200, bufferSize: 1 << 22 });
		this.writer = this.port.writable.getWriter();
		this.reader = this.port.readable.getReader();
		this.pump();
	}
	async pump() {
		try {
			for (;;) {
				const { value, done } = await this.reader.read();
				if (done) break;
				for (const b of value) this.buf.push(b);
				if (this.waiter) { const w = this.waiter; this.waiter = null; w(); }
			}
		} catch (e) {
			this.lost = true;
		}
		if (this.waiter) { const w = this.waiter; this.waiter = null; w(); }
	}
	flush() { this.buf.length = 0; }
	async write(b) { await this.writer.write(b instanceof Uint8Array ? b : Uint8Array.from(b)); }
	// Queue a write without waiting for Chrome to confirm it: the writer keeps order, and for a protocol
	// that waits for the radio's reply anyway, awaiting the write only adds a browser round trip.
	send(b) {
		this.writer.write(b instanceof Uint8Array ? b : Uint8Array.from(b)).catch(() => { this.lost = true; });
	}
	// Event-driven: each wait ends as soon as data arrives, instead of a timer poll. The bootloader acks
	// ~31,000 32-byte packets one by one, so per-packet latency is what sets the upload time.
	async read(n, timeout = 1000) {
		const end = performance.now() + timeout;
		while (this.buf.length < n && !this.lost) {
			const left = end - performance.now();
			if (left <= 0) break;
			await new Promise((res) => {
				const t = setTimeout(() => { if (this.waiter === done) this.waiter = null; res(); }, left);
				const done = () => { clearTimeout(t); res(); };
				this.waiter = done;
			});
		}
		return Uint8Array.from(this.buf.splice(0, Math.min(n, this.buf.length)));
	}
	async close() {
		try { await this.reader.cancel(); } catch {}
		try { this.reader.releaseLock(); } catch {}
		try { this.writer.releaseLock(); } catch {}
		try { await this.port.close(); } catch {}
	}
}

/** The radio's port: re-found without a prompt after it re-enumerates (reset, bootloader). */
export async function findPort(prompt) {
	const known = (await navigator.serial.getPorts()).filter((p) => {
		const i = p.getInfo();
		return i.usbVendorId === USB.usbVendorId && i.usbProductId === USB.usbProductId;
	});
	if (known.length) return known[0];
	if (!prompt) return null;
	return navigator.serial.requestPort({ filters: [USB] });
}

async function openPort(prompt = false, tries = 1) {
	for (let i = 0; i < tries; i++) {
		const p = await findPort(prompt);
		if (p) {
			try {
				const port = new Port(p);
				await port.open();
				return port;
			} catch {}
		}
		await sleep(1000);
	}
	return null;
}

// --------------------------------------------------------------------- debug channel (our app)

// Retried like tools/radio.py: in TNC mode a KISS frame on the same USB line can eat one reply.
async function peek(port, addr, n) {
	for (let tries = 0; tries < 3; tries++) {
		port.flush();
		await port.write([0xd0, 0x64, n, 0, ...put32(addr)]);
		const r = await port.read(5 + n, 1000);
		if (r.length === 5 + n && r[0] === 0xd0 && r[1] === n) {
			let s = 0;
			for (let i = 0; i < 4 + n; i++) s = (s + r[i]) & 0xff;
			if (s === r[4 + n]) return r.subarray(4, 4 + n);
		}
		await sleep(50);
	}
	return null;
}

async function callFn(port, fn) {
	await port.write([0xd2, 0x64, 0, 0, ...put32(fn), ...put32(0), ...put32(0), ...put32(0), ...put32(0)]);
}

async function readMods(port) {
	const h = await peek(port, MOD_AREA, 16);
	if (!h || new TextDecoder().decode(h.subarray(0, 8)) !== "D878MODS") return {};
	const n = h[10] | (h[11] << 8);
	const raw = new Uint8Array(32 * n);
	for (let off = 0; off < raw.length; off += 224) {     // one debug peek carries at most 255 bytes
		const part = await peek(port, MOD_AREA + 16 + off, Math.min(224, raw.length - off));
		if (!part) throw new Error("couldn't read the radio's mod table: try again");
		raw.set(part, off);
	}
	const mods = {};
	for (let k = 0; k < n; k++) {
		const e = raw.subarray(32 * k, 32 * k + 32);
		const name = new TextDecoder().decode(e.subarray(0, 12)).replace(/\0+$/, "");
		mods[name] = { version: e[12] | (e[13] << 8), code: le32(e, 16) };
	}
	return mods;
}

// ------------------------------------------------------------------------------ self-flash "SF"

// The flasher answers "SF?" to any USB packet that isn't exactly one 12-byte "SF" command, and a late
// reply can still be in flight after a flush. So every reply is matched to the command AND the block
// address (C/B/D); anything else is stale and skipped, never trusted. Only C and P are ever resent:
// B switches the flasher into data mode, so a resent B would be eaten as block data.
async function sfReply(port, timeout = 5000) {
	let r = await port.read(12, timeout);
	for (let guard = 0; r.length === 12 && !(r[0] === 0x53 && r[1] === 0x46) && guard < 64; guard++) {
		const more = await port.read(1, 200);           // resync on stray bytes
		if (!more.length) break;
		r = Uint8Array.from([...r.subarray(1), more[0]]);
	}
	if (r.length !== 12 || r[0] !== 0x53 || r[1] !== 0x46) return null;
	return { op: String.fromCharCode(r[2]), st: r[3], a: le32(r, 4), v: le32(r, 8) };
}

/** Wait for the reply to (op, addr), skipping stale ones; null on timeout. */
async function expect(port, op, addr, timeout = 5000) {
	const t0 = performance.now();
	for (;;) {
		const left = timeout - (performance.now() - t0);
		if (left <= 0) return null;
		const r = await sfReply(port, left);
		if (!r) return null;
		if (r.op === op && (op === "P" || op === "X" || r.a === addr)) return r;
	}
}

async function sf(port, op, a = 0, x = 0) {
	const cmd = [0x53, 0x46, op.charCodeAt(0), 0, ...put32(a), ...put32(x)];
	const tries = op === "C" || op === "P" ? 3 : 1;
	for (let i = 0; i < tries; i++) {
		await port.write(cmd);
		const r = await expect(port, op, a);
		if (r) return r;
	}
	throw new Error(`no reply from the flasher to '${op}' at ${a.toString(16)}: press Flash again (the radio is still in flash mode, don't power it off)`);
}

async function sfFlash(port, img, log, progress) {
	const total = (FL_HI - APP) / BLOCK;
	let written = 0;
	for (let i = 0; i < total; i++) {
		const a = APP + i * BLOCK;
		const data = img.subarray(a - APP, a - APP + BLOCK);
		const c = crc32(data);
		if ((await sf(port, "C", a)).v === c) { progress((i + 1) / total); continue; }
		// B is sent once. If its reply goes missing, the flasher may still be waiting for data, so the
		// data goes out anyway: a flasher that never saw B answers it with harmless SF? packets.
		await port.write([0x53, 0x46, 0x42, 0, ...put32(a), ...put32(c)]);
		const b = await expect(port, "B", a);
		if (b && b.st) throw new Error(`block ${a.toString(16)} refused (${b.st})`);
		await port.write(data);
		const d = await expect(port, "D", a, 8000);
		if (!d) throw new Error(`no confirmation for block ${a.toString(16)}: press Flash again (the radio is still in flash mode, don't power it off)`);
		if (d.st) throw new Error(`block ${a.toString(16)} failed (status ${d.st}, error ${d.v})`);
		written++;
		progress((i + 1) / total);
	}
	log(`wrote ${written} blocks, ${total - written} unchanged`);
	await sfVerify(port, img, log);
}

async function sfVerify(port, img, log) {
	for (let a = APP; a < FL_HI; a += BLOCK) {
		if ((await sf(port, "C", a)).v !== crc32(img.subarray(a - APP, a - APP + BLOCK)))
			throw new Error(`verify failed at ${a.toString(16)}: press Flash again (the radio is still in flash mode, don't power it off)`);
	}
	log("verified all " + (FL_HI - APP) / BLOCK + " blocks");
}

/** Our app with the debug channel and the selfflash mod is on `port`: start the RAM flasher. */
const FLASHER_BASE = 0x20003000, FLASHER_MAX = 0x800;    // selfflash mod: flasher copied here
const FAST_HOLE = [0x080078ec, 0x08007b28];                // dbg_fast's home, same on every model
const P3_SITES = { uv: 0x080813d4, uvii: 0x0808140c };      // task_p3's BL into dbg_fast (tools/radio.py fw_model)

export function blTarget(site, b) {
	const h1 = b[0] | (b[1] << 8), h2 = b[2] | (b[3] << 8);
	if ((h1 & 0xf800) !== 0xf000 || (h2 & 0xd000) !== 0xd000) return null;
	const S = (h1 >> 10) & 1, J1 = (h2 >> 13) & 1, J2 = (h2 >> 11) & 1;
	const I1 = 1 - (J1 ^ S), I2 = 1 - (J2 ^ S);
	let imm = (S << 24) | (I1 << 23) | (I2 << 22) | ((h1 & 0x3ff) << 12) | ((h2 & 0x7ff) << 1);
	if (S) imm -= 1 << 25;
	return (site + 4 + imm) >>> 0;
}

/** Which model's modded/debug image is running: 'uv' | 'uvii' | null. */
async function runningModel(port) {
	for (const [model, site] of Object.entries(P3_SITES)) {
		const b = await peek(port, site, 4);
		const t = b && blTarget(site, b);
		if (t !== null && t >= FAST_HOLE[0] && t < FAST_HOLE[1]) return model;
	}
	return null;
}

async function startFlasher(port, ui) {
	const mods = await readMods(port);
	if (!mods.selfflash) throw new Error("this radio runs mods without self-flash: use bootloader mode");
	const tx = await peek(port, 0x200001b1, 1);
	if (!tx) throw new Error("couldn't read the radio's state: try again");
	if (tx[0]) throw new Error("the radio is transmitting");
	// the flasher polls the app's USB endpoints directly: refuse an unexpected layout (tools/selfflash.py)
	const w = async (addr) => { const b = await peek(port, addr, 4); if (!b) throw new Error("couldn't read the radio's USB setup"); return le32(b, 0); };
	const ep1 = await w(0x40005c04), ep3 = await w(0x40005c0c), bt = (await w(0x40005c50)) & 0xfff8;
	const pma = async (off) => { const b = await peek(port, 0x40006000 + 2 * off, 2); if (!b) throw new Error("couldn't read the radio's USB setup"); return b[0] | (b[1] << 8); };
	if ((ep1 & 0x60f) !== 1 || (ep3 & 0x60f) !== 3 || (await pma(bt + 8)) >= 0x200 || (await pma(bt + 8 * 3 + 4)) >= 0x200)
		throw new Error("the radio's USB endpoints aren't laid out as expected: refusing to start the flasher");
	await callFn(port, mods.selfflash.code | 1);
	await sleep(150);
	port.flush();
	const ping = await sf(port, "P");
	if (ping.v !== 1 || ping.a < FLASHER_BASE || ping.a >= FLASHER_BASE + FLASHER_MAX)
		throw new Error(`unexpected flasher (version ${ping.v}, entry ${ping.a.toString(16)})`);
}

const reset = (port) => port.write([0x53, 0x46, 0x58, 0, 0, 0, 0, 0, 0, 0, 0, 0]);     // SF X: reset

// --------------------------------------------------------------------------------- bootloader

async function bootIdent(port) {
	port.flush();
	await port.write(new TextEncoder().encode("UPDATE"));
	const a = await port.read(1, 1000);
	if (a.length !== 1 || a[0] !== 0x06) return null;
	await port.write([0x02]);
	await sleep(300);
	const id = await port.read(64, 300);
	return id.length >= 13 ? id : null;
}

async function bootUpload(port, img, progress, log) {
	const t0 = performance.now();
	let lastLog = t0, retries = 0;
	const data = new Uint8Array(img.length + ((32 - (img.length % 32)) % 32));
	data.set(img);
	for (let off = 0; off < data.length; off += 32) {
		const blk = [...put32(APP + off), ...data.subarray(off, off + 32)];
		const sum = blk.reduce((s, x) => s + x, 0) & 0xffff;
		const pkt = [0x01, ...blk, sum & 0xff, sum >> 8, 0x06];
		let ok = false;
		for (let t = 0; t < 6 && !ok; t++) {
			// A lost ack shouldn't cost a long timeout. A resend is harmless: the bootloader's writer merges
			// each block into its 2 KB page (read-modify-write), and the post-upload verify rewrites any bad
			// block. (Lost packets were Chrome's 255 B write ring splitting writes: see Port.open.)
			if (t) { await sleep(20); port.flush(); retries++; }
			port.send(pkt);
			const r = await port.read(1, 250);
			ok = r.length === 1 && r[0] === 0x06;
		}
		if (!ok) throw new Error(`block ${(APP + off).toString(16)} not acknowledged: restart bootloader mode and try again`);
		if (off % 0x2000 === 0) progress(off / data.length);
		const now = performance.now();
		if (log && now - lastLog > 5000 && off) {
			const frac = off / data.length, rate = (now - t0) / frac;
			log(`  ${(100 * frac).toFixed(0)}% · about ${Math.round((rate - (now - t0)) / 1000)} s left` + (retries ? ` · ${retries} resent` : ""));
			lastLog = now;
		}
	}
	if (log) log(`  upload took ${Math.round((performance.now() - t0) / 1000)} s`);
	port.flush();
	await port.write([0x18]);
	const r = await port.read(1, 2000);
	if (r[0] !== 0x06) throw new Error("bootloader didn't confirm the end of the upload");
	progress(1);
}

// ------------------------------------------------------------------------------- the whole job

/**
 * Flash `img`. ui: {log(msg), progress(0..1), askBootloader(): Promise<void>, spi: Uint8Array|null,
 * model: 'uv'|'uvii' (the image's model: the buttonless path refuses a radio of the other model)}.
 * Path: our app with selfflash -> buttonless; a running flasher -> resume; else bootloader (PTT+PF3).
 */
export async function flash(img, ui) {
	let port = await openPort(true);
	if (!port) throw new Error("no radio selected");
	try {
		// probe: our debug channel answers a peek; a running flasher answers "SF?". Retried: in TNC mode a
		// KISS frame can eat one reply, and a wrong "neither" sends the user to bootloader mode.
		let flasher = false, app = false;
		for (let tries = 0; tries < 3 && !flasher && !app; tries++) {
			port.flush();
			await port.write([0xd0, 0x64, 4, 0, ...put32(APP)]);
			const r = await port.read(12, 1000);
			flasher = r.length >= 3 && r[0] === 0x53 && r[1] === 0x46 && r[2] === 0x3f;
			app = !flasher && r.length >= 9 && r[0] === 0xd0 && r[1] === 4;
			await sleep(50);
		}
		port.flush();
		if (app) {
			const running = await runningModel(port);
			if (running !== ui.model)
				throw new Error(`this radio is an ${running === "uv" ? "AT-D878UV" : running === "uvii" ? "AT-D878UVII" : "unknown model"}, but you loaded ${ui.model === "uv" ? "AT-D878UV" : "AT-D878UVII"} firmware: load the zip for your radio`);
			ui.log("radio already runs the mods: flashing without buttons");
			await startFlasher(port, ui);
		} else if (flasher) {
			ui.log("a flasher is already running: resuming");
		}
		if (app || flasher) {
			await sfFlash(port, img, ui.log, ui.progress);
			await reset(port);
			ui.log("done: the radio restarts with the new firmware");
			return;
		}
		// bootloader path
		await port.close();
		port = null;
		await ui.askBootloader();
		let id = null;
		for (let t = 0; t < 90 && !id; t++) {
			port = await openPort(false);
			if (port) {
				id = await bootIdent(port);
				if (!id) { await port.close(); port = null; }
			}
			if (!id) await sleep(2000);
		}
		if (!id) throw new Error("no radio in bootloader mode (power on holding PTT + PF3)");
		if (ui.spi) {
			const model = ui.spi.subarray(14, 20), hw = ui.spi.subarray(22, 26);
			if (hex(id.subarray(1, 7)) !== hex(model) || hex(id.subarray(9, 13)) !== hex(hw))
				throw new Error("this radio doesn't match the firmware you loaded (UV vs UVII?)");
		}
		ui.log("bootloader found: uploading (about 2 minutes)");
		await bootUpload(port, img, ui.progress, ui.log);
		await port.close();
		port = null;
		// read everything back through the new image's own flasher, like tools/flash.py
		ui.log("uploaded: waiting for the radio to start (power-cycle it if it doesn't within a minute)");
		for (let t = 0; t < 45 && !port; t++) {
			await sleep(2000);
			const p = await openPort(false);
			if (p && (await peek(p, APP, 4))) port = p;
			else if (p) await p.close();
		}
		if (!port) throw new Error("the radio didn't come back with the new firmware: power-cycle it, then press Flash again to verify");
		ui.log("new firmware is running: verifying");
		await startFlasher(port, ui);
		await sfVerify(port, img, ui.log);
		await reset(port);
		ui.log("done: verified, the radio restarts");
	} finally {
		if (port) await port.close();
	}
}
