const express = require('express');
const store = require('./store');

const app = express();
app.use(express.json({ limit: '100kb' }));

const TYPES = ['pencurian', 'jambret', 'begal', 'pelecehan', 'jalan_gelap', 'lainnya'];
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function validate(b) {
  if (!b || typeof b !== 'object') return 'body tidak valid';
  if (typeof b.id !== 'string' || !UUID.test(b.id)) return 'id harus berupa UUID';
  if (!TYPES.includes(b.typeKey)) return 'typeKey tidak dikenal';
  if (typeof b.lat !== 'number' || b.lat < -90 || b.lat > 90) return 'lat tidak valid';
  if (typeof b.lng !== 'number' || b.lng < -180 || b.lng > 180) return 'lng tidak valid';
  if (!Number.isFinite(b.timeMillis) || b.timeMillis > Date.now() + 60000)
    return 'timeMillis tidak valid atau di masa depan';
  if (b.note != null && (typeof b.note !== 'string' || b.note.length > 500))
    return 'note maksimal 500 karakter';
  if (b.locationName != null && typeof b.locationName !== 'string')
    return 'locationName harus berupa teks';
  return null;
}

async function processReport(b, deviceId) {
  const error = validate(b);
  if (error) return { id: b && b.id, status: 'invalid', error };

  const now = new Date().toISOString(); // jam server, bukan jam HP
  const created = await store.insertIfNew({
    id: b.id,
    deviceId,
    type: b.typeKey,
    lat: b.lat,
    lng: b.lng,
    locationName: b.locationName || null,
    occurredAt: new Date(b.timeMillis).toISOString(),
    note: (b.note || '').trim(),
    status: 'pending',
    createdAt: now,
    updatedAt: now,
  });
  return { id: b.id, status: created ? 'created' : 'duplicate' };
}

const deviceIdOf = req => req.get('X-Device-Id') || 'anonymous';

// 1 laporan
app.post('/reports', async (req, res) => {
  const result = await processReport(req.body, deviceIdOf(req));
  if (result.status === 'invalid') return res.status(400).json(result);
  res.status(result.status === 'created' ? 201 : 200).json(result);
});

// banyak laporan sekaligus (antrean offline)
app.post('/sync', async (req, res) => {
  const list = req.body && req.body.reports;
  if (!Array.isArray(list) || list.length === 0 || list.length > 100)
    return res.status(400).json({ error: 'reports harus array berisi 1-100 item' });

  const results = [];
  for (const item of list) results.push(await processReport(item, deviceIdOf(req)));
  res.json({ results, serverTime: new Date().toISOString() });
});

// ambil data terbaru
app.get('/sync', async (req, res) => {
  const since = req.query.since || '1970-01-01T00:00:00.000Z';
  if (isNaN(Date.parse(since))) return res.status(400).json({ error: 'since bukan waktu ISO' });
  const reports = await store.changedSince(since);
  res.json({ reports, serverTime: new Date().toISOString() });
});

const PORT = process.env.PORT || 3000;
app.listen(PORT, '0.0.0.0', () => console.log(`Server jalan di port ${PORT}`));