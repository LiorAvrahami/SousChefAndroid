#!/usr/bin/env node
// Hands Claude's answer back to the Sous Chef app on the phone.
//
//   node brain/send.mjs --id <request id> --key <one-time key> answer.json
//
// The app cannot be called from outside, so the answer is left on the branch `claude/lab` of this
// repository, where the phone picks it up. This repository is public and recipes and comments are
// private, so the answer is encrypted with a one-time key that only the phone and this run know.
import { createCipheriv, randomBytes } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const BRANCH = 'claude/lab'
const KEEP = 60 // old answers are worthless once the phone has read them
const REPO = dirname(dirname(fileURLToPath(import.meta.url)))

function fail(message) {
  console.error(`NOT SENT: ${message}`)
  process.exit(1)
}

export function encrypt(text, key, id, iv = randomBytes(12)) {
  const cipher = createCipheriv('aes-256-gcm', key, iv)
  cipher.setAAD(Buffer.from(id, 'utf8'))
  return Buffer.concat([iv, cipher.update(text, 'utf8'), cipher.final(), cipher.getAuthTag()]).toString('base64url')
}

function parseArgs(argv) {
  const options = {}
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--id') options.id = argv[++i]
    else if (argv[i] === '--key') options.key = argv[++i]
    else options.file = argv[i]
  }
  return options
}

const git = (dir, ...args) => execFileSync('git', ['-C', dir, ...args], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim()

function tryGit(dir, ...args) {
  try {
    git(dir, ...args)
    return true
  } catch {
    return false
  }
}

function push(id, answer) {
  const box = mkdtempSync(join(tmpdir(), 'souschef-lab-'))
  rmSync(box, { recursive: true })
  const remote = `refs/remotes/origin/${BRANCH}`
  try {
    if (tryGit(REPO, 'fetch', '--depth=1', 'origin', `+refs/heads/${BRANCH}:${remote}`)) {
      git(REPO, 'worktree', 'add', '--force', '--detach', box, remote)
    } else {
      git(REPO, 'worktree', 'add', '--force', '--detach', box)
      git(box, 'switch', '--orphan', `lab-${id}`) // an empty branch: the answers have nothing to do with the code
      writeFileSync(join(box, 'README.md'), 'Encrypted notes from Claude to the Sous Chef app. Written by brain/send.mjs, read by the phone.\n')
    }
    const folder = join(box, 'answers')
    mkdirSync(folder, { recursive: true })
    writeFileSync(join(folder, `${id}.txt`), answer + '\n')
    readdirSync(folder)
      .map((name) => ({ name, time: Number(name.split('-')[0]) || 0 }))
      .sort((a, b) => b.time - a.time)
      .slice(KEEP)
      .forEach(({ name }) => rmSync(join(folder, name)))
    git(box, 'add', '-A')
    git(box, '-c', 'user.name=Sous Chef', '-c', 'user.email=noreply@anthropic.com', 'commit', '-q', '-m', `Answer ${id}`)
    git(box, 'push', 'origin', `HEAD:refs/heads/${BRANCH}`)
  } finally {
    tryGit(REPO, 'worktree', 'remove', '--force', box)
    tryGit(REPO, 'branch', '-D', `lab-${id}`)
    if (existsSync(box)) rmSync(box, { recursive: true, force: true })
  }
}

function main() {
  const { id, key, file } = parseArgs(process.argv.slice(2))
  if (!id || !key || !file) fail('usage: node brain/send.mjs --id <request id> --key <one-time key> answer.json')
  if (!/^\d{10,16}-[a-z0-9]{4,24}$/.test(id)) fail(`"${id}" is not a request id from the app`)
  const secret = Buffer.from(key, 'base64url')
  if (secret.length !== 32) fail('the key must be the 43-character "key" of the request')
  if (!existsSync(file)) fail(`${file} does not exist`)
  if (statSync(file).size > 200_000) fail('the answer is too long')

  let answer
  try {
    answer = JSON.parse(readFileSync(file, 'utf8'))
  } catch (e) {
    fail(`${file} is not valid JSON: ${e.message}`)
  }
  if (answer === null || typeof answer !== 'object' || Array.isArray(answer)) fail('the answer must be one JSON object')

  const sealed = encrypt(JSON.stringify(answer), secret, id)
  for (let attempt = 1; ; attempt++) {
    try {
      push(id, sealed)
      console.log(`SENT: answer ${id} is waiting for the phone on branch ${BRANCH}.`)
      return
    } catch (e) {
      // Two answers at the same moment: fetch the other one and try again.
      if (attempt >= 5) fail(`could not push: ${e.stderr || e.message}`)
      Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, attempt * 1500)
    }
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main()
