/**
 * 脚本计时工具（共享，无副作用）。
 *
 * 设计约束：
 *   1. 只测量、不改变任何测试行为：不参与断言、不影响退出码、不改变请求顺序；
 *   2. 输出为纯数据，便于写进各脚本原有的 --out JSON；
 *   3. 无依赖，Node 18+ 原生即可（四个脚本共用同一份，避免各写一套）。
 *
 * 用法：
 *   const t = createTimer();
 *   t.start('total');
 *   ...
 *   t.start('phase:login');
 *   ...
 *   t.end('phase:login');
 *   ...
 *   const timing = t.finish();      // { totalMs, phases: [{name, ms, share}], startedAt }
 */

export function createTimer() {
  const startedAt = new Date().toISOString();
  const t0 = process.hrtime.bigint();
  const open = new Map();
  const phases = [];
  let totalMs = null;

  const nowMs = () => Number(process.hrtime.bigint() - t0) / 1e6;
  const fixed = (ms) => Math.round(ms * 10) / 10;

  return {
    /** 开始一个阶段（同名阶段可重复开始，会累加）。 */
    start(name) {
      open.set(name, nowMs());
    },
    /** 结束一个阶段；未 start 过则忽略（避免影响主流程）。 */
    end(name) {
      const from = open.get(name);
      if (from === undefined) return;
      open.delete(name);
      const ms = nowMs() - from;
      const hit = phases.find((p) => p.name === name);
      if (hit) hit.ms = fixed(hit.ms + ms);
      else phases.push({ name, ms: fixed(ms) });
    },
    /** 包住一段异步逻辑，异常也照常抛出（只记录）。 */
    async wrap(name, fn) {
      this.start(name);
      try {
        return await fn();
      } finally {
        this.end(name);
      }
    },
    /** 结束计时并产出可序列化结构。重复调用返回同一结果。 */
    finish() {
      if (totalMs === null) {
        for (const name of [...open.keys()]) this.end(name);
        totalMs = nowMs();
      }
      const phasesOut = phases
        .map((p) => ({
          name: p.name,
          ms: p.ms,
          share: totalMs > 0 ? Math.round((p.ms / totalMs) * 1000) / 1000 : 0,
        }))
        .sort((a, b) => b.ms - a.ms);
      return {
        totalMs: fixed(totalMs),
        startedAt,
        phases: phasesOut,
      };
    },
  };
}

/** 一行人类可读摘要，形如：total=1.2s | http=0.9s(75%) login=0.2s(17%) */
export function formatTiming(timing, top = 4) {
  if (!timing) return '';
  const head = `total=${(timing.totalMs / 1000).toFixed(2)}s`;
  const rest = (timing.phases || [])
    .slice(0, top)
    .map((p) => `${p.name}=${(p.ms / 1000).toFixed(2)}s(${Math.round(p.share * 100)}%)`);
  return [head, ...rest].join(' | ');
}
