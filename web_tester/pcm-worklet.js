// Dedicated AudioWorkletProcessor: downsamples native browser audio (44.1k/48k/96kHz)
// to 16 kHz Int16 mono PCM in exact 100ms chunks (1,600 samples = 3,200 bytes) on the audio thread.

class CabinPcmProcessor extends AudioWorkletProcessor {
  constructor() {
    super();
    this._targetRate = 16000;
    this._chunkSamples = 1600; // 100ms @ 16kHz (optimal Gemini Live frame size)
    this._ratio = sampleRate / this._targetRate;
    this._phase = 0;
    this._out = new Int16Array(this._chunkSamples);
    this._outIdx = 0;
    this._sumSq = 0;
    this._rmsCount = 0;
    this._lastSample = 0;
  }

  process(inputs) {
    const input = inputs[0];
    if (!input || input.length === 0) return true;
    const ch0 = input[0];
    if (!ch0 || ch0.length === 0) return true;

    const ch1 = input.length > 1 ? input[1] : null;
    const len = ch0.length;

    // Accumulate RMS on the dedicated audio thread
    for (let i = 0; i < len; i++) {
      const s = ch1 ? 0.5 * (ch0[i] + ch1[i]) : ch0[i];
      this._sumSq += s * s;
    }
    this._rmsCount += len;

    // Linearly interpolated downsampling to 16kHz Int16 PCM
    let pos = this._phase;
    while (pos < len) {
      const idx = Math.floor(pos);
      const frac = pos - idx;
      const s0 = idx === 0 && pos < 1 ? this._lastSample : (ch1 ? 0.5 * (ch0[idx] + ch1[idx]) : ch0[idx]);
      const nextIdx = Math.min(idx + 1, len - 1);
      const s1 = ch1 ? 0.5 * (ch0[nextIdx] + ch1[nextIdx]) : ch0[nextIdx];
      const interp = Math.max(-1, Math.min(1, s0 + (s1 - s0) * frac));
      this._out[this._outIdx++] = interp < 0 ? (interp * 0x8000) | 0 : (interp * 0x7fff) | 0;

      if (this._outIdx >= this._chunkSamples) {
        const rms = this._rmsCount > 0 ? Math.sqrt(this._sumSq / this._rmsCount) : 0;
        const payload = this._out;
        this._out = new Int16Array(this._chunkSamples);
        this._outIdx = 0;
        this._sumSq = 0;
        this._rmsCount = 0;
        this.port.postMessage({ pcm: payload.buffer, rms }, [payload.buffer]);
      }
      pos += this._ratio;
    }
    this._phase = pos - len;
    this._lastSample = ch1 ? 0.5 * (ch0[len - 1] + ch1[len - 1]) : ch0[len - 1];
    return true;
  }
}

registerProcessor("cabin-pcm-processor", CabinPcmProcessor);
