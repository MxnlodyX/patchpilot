const assert = require('node:assert/strict');
const test = require('node:test');
const { isRegistryInspection } = require('../../main/resources/npm/registry-bundles.cjs');

const origin = 'https://registry.npmjs.org/';
const tarball = origin + '@scope/tool/-/tool-1.2.3.tgz';
const options = {
  resolved: tarball,
  allowRemote: 'none',
  registry: origin,
  integrity: 'sha512-YWJjZA==',
  Arborist: function Arborist() {},
};

test('permits inspection of an integrity-pinned registry bundle', () => {
  assert.equal(isRegistryInspection(tarball, options), true);
  assert.equal(isRegistryInspection(tarball, { ...options, integrity: null }), false);
  assert.equal(isRegistryInspection(tarball, { ...options, Arborist: null }), false);
  assert.equal(isRegistryInspection(tarball, { ...options, registry: 'https://other.example/' }), false);
});

test('rejects direct specs, non-registry tarballs, and noncanonical registry URLs', () => {
  for (const spec of [
    '@scope/tool@' + tarball,
    'https://other.example/@scope/tool/-/tool-1.2.3.tgz',
    'https://registry.npmjs.org.other.example/tool/-/tool-1.2.3.tgz',
    'https://user@registry.npmjs.org/tool/-/tool-1.2.3.tgz',
    origin + 'tool/-/tool-1.2.3.tgz?redirect=1',
    origin + 'other/../tool/-/tool-1.2.3.tgz',
    origin + 'tool/-/other-1.2.3.tgz',
  ]) {
    assert.equal(isRegistryInspection(spec, { ...options, resolved: spec }), false, spec);
  }
});
