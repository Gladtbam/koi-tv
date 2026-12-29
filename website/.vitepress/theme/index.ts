import DefaultTheme from 'vitepress/theme'
import { useData, withBase, type Theme } from 'vitepress'
import { defineComponent, h } from 'vue'
import './koi.css'

/** 首页标题下面的大图，写在 index.md 开头的 screenshot 里。 */
const HeroScreenshot = defineComponent(() => {
  const { frontmatter } = useData()
  return () => {
    const { src, alt } = frontmatter.value.screenshot ?? {}
    return src && h('img', { class: 'hero-shot', src: withBase(src), alt, width: 1280, height: 720 })
  }
})

export default {
  extends: DefaultTheme,
  Layout: () => h(DefaultTheme.Layout, null, { 'home-hero-after': () => h(HeroScreenshot) }),
} satisfies Theme
