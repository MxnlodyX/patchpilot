const { createHash } = require('node:crypto');
const { createWriteStream } = require('node:fs');
const { access, mkdir, mkdtemp, rename, rm } = require('node:fs/promises');
const { createRequire } = require('node:module');
const { join } = require('node:path');
const { Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const { pathToFileURL } = require('node:url');

const registry = 'https://registry.npmjs.org/';
const tarballPath = /^\/(?:@[a-z0-9._~-]+\/)?([a-z0-9._~-]+)\/-\/\1-[a-z0-9._+~-]+\.tgz$/i;
const sri = /^sha(?:1|256|384|512)-[a-z0-9+/]+={0,2}$/i;
const byteLimit = 128 * 1024 * 1024;

function isRegistryInspection(spec, options) {
  if (typeof spec !== 'string' || options?.resolved !== spec || options.allowRemote !== 'none'
      || options.registry !== registry || typeof options.Arborist !== 'function'
      || !sri.test(String(options.integrity ?? ''))) {
    return false;
  }
  try {
    const url = new URL(spec);
    return url.origin === 'https://registry.npmjs.org' && url.href === spec && !url.username && !url.password
      && !url.search && !url.hash && tarballPath.test(url.pathname);
  } catch {
    return false;
  }
}

async function download(spec, options) {
  const directory = join(options.cache, 'patchpilot-registry');
  const key = createHash('sha256').update(spec + '\n' + options.integrity).digest('hex');
  const dest = join(directory, key + '.tgz');
  try {
    await access(dest);
    return dest;
  } catch (error) {
    if (error.code !== 'ENOENT') throw error;
  }

  await mkdir(directory, { recursive: true });
  const scratch = await mkdtemp(join(directory, 'fetch-'));
  try {
    const response = await fetch(spec, { redirect: 'error', signal: AbortSignal.timeout(20_000) });
    if (!response.ok || !response.body) {
      await response.body?.cancel();
      throw Object.assign(new Error('Could not download the npm registry bundle'), { code: `E${response.status}` });
    }
    const file = join(scratch, 'package.tgz');
    let bytes = 0;
    await pipeline(response.body, new Transform({
      transform(chunk, encoding, callback) {
        bytes += chunk.length;
        if (bytes > byteLimit) callback(new Error('The npm registry bundle exceeds 128 MiB'));
        else callback(null, chunk);
      },
    }), createWriteStream(file, { flags: 'wx' }));
    await rename(file, dest);
    return dest;
  } finally {
    await rm(scratch, { recursive: true, force: true });
  }
}

function installRegistryBundleSupport(pacote) {
  const extract = pacote.extract;
  pacote.extract = async function (spec, dest, options) {
    if (!isRegistryInspection(spec, options)) return extract.call(this, spec, dest, options);
    // npm's lockfile-only resolver passes a bare registry URL when it inspects
    // a bundle. Download only that known tarball and let pacote verify its SRI.
    const local = pathToFileURL(await download(spec, options)).href;
    return extract.call(this, local, dest, { ...options, allowFile: 'all', resolved: local });
  };
}

if (require.main === module) {
  process.argv.splice(1, 1);
  const cli = process.argv[1];
  const fromCli = createRequire(cli);
  const fromArborist = createRequire(fromCli.resolve('@npmcli/arborist'));
  installRegistryBundleSupport(fromArborist('pacote'));
  require(cli);
}

module.exports = { isRegistryInspection };
