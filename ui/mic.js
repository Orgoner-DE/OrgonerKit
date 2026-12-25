// Mikrofon: Rumpeln weg, angehoben und begrenzt, in 20-ms-Paketen
registerProcessor('mic', class extends AudioWorkletProcessor {
  constructor() { super(); this.o = new Int16Array(160); this.n = 0; this.x = this.y = 0; this.g = 1; this.a = Math.exp(-2 * Math.PI * 150 / sampleRate); this.pk = 0; }
  process(i) {
    const d = i[0][0]; if (!d) return true;
    for (const v of d) { this.y = this.a * (this.y + v - this.x); this.x = v; let s = this.y * 2.2; const m = Math.abs(s) * this.g; if (m > .85) this.g *= .85 / m; else this.g = Math.min(1, this.g + .0004); s = Math.max(-.95, Math.min(.95, s * this.g)); this.pk = Math.max(this.pk, Math.abs(s)); this.o[this.n++] = s * 32767; if (this.n === 160) { this.port.postMessage({ b: this.o.buffer, p: this.pk }, [this.o.buffer]); this.o = new Int16Array(160); this.n = 0; this.pk = 0; } }
    return true;
  }
});
