/** 构建后检查站内链接和图片：页面、# 后面的标题、图片文件都要存在。VitePress 自己只查页面，不查标题。用法：npm run build && npm run check */
import { readdirSync, readFileSync, existsSync } from 'node:fs'
import { join, relative } from 'node:path'

const dist = new URL('.vitepress/dist/', import.meta.url).pathname
const base = '/koi-tv/'
const pages = readdirSync(dist, { recursive: true }).map(String).filter((file) => file.endsWith('.html'))
const read = new Map(pages.map((file) => [file, readFileSync(join(dist, file), 'utf8')]))
const ids = new Map([...read].map(([file, html]) => [file, new Set([...html.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]))]))

function pageOf(path) {
  const clean = decodeURIComponent(path).replace(/^\//, '')
  return [clean, `${clean}.html`, join(clean, 'index.html')].find((file) => ids.has(file))
}

const problems = []
for (const [file, html] of read) {
  for (const [, src] of html.matchAll(/<img [^>]*src="([^"]+)"/g)) {
    if (src.startsWith(base) && !existsSync(join(dist, decodeURIComponent(src.slice(base.length))))) problems.push(`${file}: 没有 ${src} 这张图`)
  }
  for (const [, href] of html.matchAll(/<a [^>]*href="([^"]+)"/g)) {
    const url = new URL(href.replaceAll('&amp;', '&'), `https://site${base}${file.replace(/index\.html$/, '')}`)
    if (url.host !== 'site') continue
    if (!url.pathname.startsWith(base)) {
      problems.push(`${file}: ${href} 不在网站里`)
      continue
    }
    const path = url.pathname.slice(base.length)
    const target = pageOf(path) ?? (path === '' ? 'index.html' : undefined)
    if (!target) {
      if (!existsSync(join(dist, decodeURIComponent(path)))) problems.push(`${file}: 没有 ${href} 这个页面`)
    } else if (url.hash && !ids.get(target).has(decodeURIComponent(url.hash.slice(1)))) {
      problems.push(`${file}: ${relative('.', target)} 里没有 ${decodeURIComponent(url.hash)}`)
    }
  }
}
if (problems.length > 0) {
  console.error([...new Set(problems)].join('\n'))
  process.exit(1)
}
console.log(`${pages.length} 个页面的站内链接和图片都有效`)
