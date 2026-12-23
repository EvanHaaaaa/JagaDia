const reports = new Map();

module.exports = {
  // true = data baru disimpan, false = id sudah ada (duplikat)
  async insertIfNew(report) {
    if (reports.has(report.id)) return false;
    reports.set(report.id, report);
    return true;
  },
  async changedSince(sinceIso) {
    return [...reports.values()].filter(r => r.updatedAt > sinceIso);
  },
};