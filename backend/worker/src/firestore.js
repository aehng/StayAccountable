// The few Firestore REST calls the worker needs.
import { accessToken } from './google.js';

const EPOCH = new Date(0);

function toValue(value) {
  if (value === null) return { nullValue: null };
  if (value instanceof Date) return { timestampValue: value.toISOString() };
  if (typeof value === 'boolean') return { booleanValue: value };
  if (typeof value === 'number') return Number.isInteger(value) ? { integerValue: String(value) } : { doubleValue: value };
  if (typeof value === 'string') return { stringValue: value };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(toValue) } };
  return { mapValue: { fields: toFields(value) } };
}

function fromValue(value) {
  if ('timestampValue' in value) return new Date(value.timestampValue);
  if ('integerValue' in value) return Number(value.integerValue);
  if ('mapValue' in value) return fromFields(value.mapValue.fields);
  if ('arrayValue' in value) return (value.arrayValue.values ?? []).map(fromValue);
  return Object.values(value)[0];
}

const toFields = (object) => Object.fromEntries(Object.entries(object).map(([k, v]) => [k, toValue(v)]));
const fromFields = (fields = {}) => Object.fromEntries(Object.entries(fields).map(([k, v]) => [k, fromValue(v)]));

export class Firestore {
  constructor(env, fetcher) {
    this.env = env;
    this.fetch = fetcher;
    const host = env.FIRESTORE_EMULATOR_HOST;
    this.base = host ? `http://${host}/v1` : 'https://firestore.googleapis.com/v1';
    this.root = `projects/${env.FIREBASE_PROJECT_ID}/databases/(default)/documents`;
  }

  name(path) { return `${this.root}/${path}`; }

  async call(url, method = 'GET', body) {
    const token = this.env.FIRESTORE_EMULATOR_HOST ? 'owner' : await accessToken(this.env, this.fetch);
    const response = await this.fetch(`${this.base}/${url}`, {
      method,
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: body && JSON.stringify(body),
    });
    if (response.status === 404 && method === 'GET') return null;
    if (!response.ok) throw new Error(`Firestore ${method} failed: ${response.status} ${await response.text()}`);
    return response.json();
  }

  document(raw) {
    const path = raw.name.slice(raw.name.indexOf('/documents/') + '/documents/'.length);
    const parts = path.split('/');
    return { path, id: parts.at(-1), parts, data: fromFields(raw.fields), raw };
  }

  async get(path) {
    const raw = await this.call(this.name(path));
    return raw && this.document(raw).data;
  }

  async list(path, pageSize = 100) {
    const result = await this.call(`${this.name(path)}?pageSize=${pageSize}`);
    return (result?.documents ?? []).map((raw) => this.document(raw));
  }

  /** One page of a collection, and the token for the next ('' when that was the last). */
  async page(path, pageSize, pageToken = '') {
    const result = await this.call(`${this.name(path)}?pageSize=${pageSize}&pageToken=${encodeURIComponent(pageToken)}&mask.fieldPaths=__name__`);
    return { documents: (result?.documents ?? []).map((raw) => this.document(raw)), next: result?.nextPageToken ?? '' };
  }

  async getAll(paths) {
    if (!paths.length) return new Map();
    const result = await this.call(`${this.root}:batchGet`, 'POST', { documents: paths.map((p) => this.name(p)) });
    return new Map(result.filter((r) => r.found).map((r) => [this.document(r.found).path, this.document(r.found)]));
  }

  /** `where` is a list of [field, operator, value]. Results are ordered by `orderBy` then document name. */
  async query({ collection, parent, group = false, where = [], orderBy, startAt, limit }) {
    const filters = where.map(([field, op, value]) => ({ fieldFilter: { field: { fieldPath: field }, op, value: toValue(value) } }));
    const structuredQuery = {
      from: [{ collectionId: collection, allDescendants: group }],
      where: filters.length === 1 ? filters[0] : { compositeFilter: { op: 'AND', filters } },
      orderBy: orderBy && [orderBy, '__name__'].map((fieldPath) => ({ field: { fieldPath }, direction: 'ASCENDING' })),
      startAt,
      limit,
    };
    const result = await this.call(`${parent ? this.name(parent) : this.root}:runQuery`, 'POST', { structuredQuery });
    return result.filter((r) => r.document).map((r) => this.document(r.document));
  }

  /** Documents whose timestamp `field` has been set. */
  having(collection, field, { group = false, limit } = {}) {
    return this.query({ collection, group, where: [[field, 'GREATER_THAN', EPOCH]], orderBy: field, limit });
  }

  commit(writes) { return writes.length ? this.call(`${this.root}:commit`, 'POST', { writes }) : null; }

  replace(path, data) { return { update: { name: this.name(path), fields: toFields(data) } }; }

  /** Changes some fields, only if the document is unchanged since `updateTime` when that is given. */
  merge(path, data, updateTime) {
    return {
      ...this.replace(path, data),
      updateMask: { fieldPaths: Object.keys(data) },
      currentDocument: updateTime ? { updateTime } : { exists: true },
    };
  }

  /** Adds to number fields, creating the document if needed. */
  add(path, amounts) {
    return {
      transform: {
        document: this.name(path),
        fieldTransforms: Object.entries(amounts).map(([fieldPath, amount]) => ({ fieldPath, increment: toValue(amount) })),
      },
    };
  }

  remove(path) { return { delete: this.name(path) }; }

  set(path, data) { return this.commit([this.replace(path, data)]); }
}
