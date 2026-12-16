#!/usr/bin/env node
import { spawn } from 'node:child_process'

const apps = ['@wz/portal', '@wz/table', '@wz/admin']
const npmCmd = process.platform === 'win32' ? 'npm.cmd' : 'npm'
const task = process.argv[2] || 'build'

const results = await Promise.all(
  apps.map(
    (app) =>
      new Promise((resolve) => {
        const child = spawn(npmCmd, ['-w', app, 'run', task], {
          stdio: 'inherit',
          shell: process.platform === 'win32'
        })
        child.on('exit', (code) => resolve({ app, code: code ?? 1 }))
      })
  )
)

const failed = results.filter((r) => r.code !== 0)
if (failed.length > 0) {
  console.error(`Failed ${task}: ${failed.map((f) => f.app).join(', ')}`)
  process.exit(1)
}
