import { defineConfig, type DefaultTheme } from 'vitepress'
import { tokenize } from './tokenize'

const repository = 'https://github.com/Gladtbam/koi-tv'

/** 使用说明的各页，中英文顺序一样。 */
const guide: { zh: string; en: string; pages: [slug: string, zh: string, en: string][] }[] = [
  {
    zh: '开始使用',
    en: 'Getting started',
    pages: [
      ['install', '下载和安装', 'Download and install'],
      ['connect', '连接和登录', 'Connect and sign in'],
      ['accounts', '账号和 PIN', 'Accounts and PINs'],
    ],
  },
  {
    zh: '浏览',
    en: 'Browsing',
    pages: [
      ['browse', '浏览和搜索', 'Browse and search'],
      ['appearance', '界面和首页', 'Appearance and home page'],
    ],
  },
  {
    zh: '播放',
    en: 'Playback',
    pages: [
      ['controls', '遥控器和控制栏', 'Remote and player controls'],
      ['playback', '续播和连播', 'Resuming and playing on'],
      ['subtitles', '字幕', 'Subtitles'],
      ['fonts', '字幕字体', 'Subtitle fonts'],
      ['audio', '声音', 'Sound'],
      ['picture', '画质和画面', 'Quality and picture'],
      ['network', '网络和缓冲', 'Network and buffering'],
    ],
  },
  {
    zh: '更多',
    en: 'More',
    pages: [
      ['remote', '手机遥控和投屏', 'Phone remote and casting'],
      ['watch-together', '一起看', 'Watch together'],
      ['settings', '管理设置', 'Managing settings'],
      ['troubleshooting', '排查和反馈', 'Troubleshooting and feedback'],
    ],
  },
]

const texts = {
  zh: { prefix: '', formats: '支持的格式', changelog: '版本历史', guide: '使用说明', privacy: '隐私政策', terms: '使用条款', credits: '截图素材' },
  en: { prefix: '/en', formats: 'Supported formats', changelog: 'Version history', guide: 'Guide', privacy: 'Privacy policy', terms: 'Terms of use', credits: 'Screenshot credits' },
}

function theme(language: 'zh' | 'en'): DefaultTheme.Config {
  const { prefix, ...text } = texts[language]
  return {
    nav: [
      { text: text.guide, link: `${prefix}/guide/install`, activeMatch: `^${prefix}/guide/` },
      { text: text.formats, link: `${prefix}/formats` },
      { text: text.changelog, link: `${prefix}/changelog` },
    ],
    sidebar: [
      ...guide.map((group) => ({
        text: group[language],
        items: group.pages.map(([slug, zh, en]) => ({
          text: language === 'zh' ? zh : en,
          link: `${prefix}/guide/${slug}`,
        })),
      })),
      {
        text: 'Koi',
        items: [
          { text: text.formats, link: `${prefix}/formats` },
          { text: text.changelog, link: `${prefix}/changelog` },
          { text: text.privacy, link: `${prefix}/privacy` },
          { text: text.terms, link: `${prefix}/terms` },
          { text: text.credits, link: `${prefix}/credits` },
        ],
      },
    ],
  }
}

export default defineConfig({
  title: 'Koi',
  base: '/koi-tv/',
  cleanUrls: true,
  lastUpdated: true,
  srcExclude: ['README.md'],
  head: [
    ['link', { rel: 'icon', type: 'image/svg+xml', href: '/koi-tv/logo.svg' }],
    ['meta', { name: 'theme-color', content: '#101216' }],
  ],
  markdown: { image: { lazyLoading: true } },
  sitemap: { hostname: 'https://gladtbam.github.io/koi-tv/' },
  locales: {
    root: {
      label: '简体中文',
      lang: 'zh-CN',
      description: '面向 Android TV 的 Jellyfin / Emby 播放器，在中低端设备上也能逐帧准确地渲染 ASS 字幕。',
      themeConfig: {
        ...theme('zh'),
        outline: { label: '本页内容', level: [2, 3] },
        docFooter: { prev: '上一页', next: '下一页' },
        lastUpdated: { text: '更新时间', formatOptions: { dateStyle: 'medium' } },
        editLink: { pattern: `${repository}/edit/main/website/:path`, text: '在 GitHub 上修改这一页' },
        langMenuLabel: '切换语言',
        returnToTopLabel: '回到顶部',
        sidebarMenuLabel: '目录',
        darkModeSwitchLabel: '深色模式',
        lightModeSwitchTitle: '切换到浅色',
        darkModeSwitchTitle: '切换到深色',
        skipToContentLabel: '跳到正文',
        footer: { message: 'GPL-3.0-or-later', copyright: '<a href="/koi-tv/privacy">隐私政策</a> · <a href="/koi-tv/terms">使用条款</a>' },
        notFound: { title: '没有这个页面', quote: '地址可能已经变了。', linkText: '回到首页', linkLabel: '回到首页' },
      },
    },
    en: {
      label: 'English',
      lang: 'en',
      description: 'An Android TV player for Jellyfin and Emby that renders ASS subtitles frame-accurately, even on low-end devices.',
      themeConfig: {
        ...theme('en'),
        outline: { level: [2, 3] },
        lastUpdated: { text: 'Updated', formatOptions: { dateStyle: 'medium' } },
        editLink: { pattern: `${repository}/edit/main/website/:path`, text: 'Edit this page on GitHub' },
        footer: { message: 'GPL-3.0-or-later', copyright: '<a href="/koi-tv/en/privacy">Privacy policy</a> · <a href="/koi-tv/en/terms">Terms of use</a>' },
      },
    },
  },
  themeConfig: {
    logo: '/logo.svg',
    socialLinks: [{ icon: 'github', link: repository }],
    search: {
      provider: 'local',
      options: {
        miniSearch: {
          options: { tokenize },
          searchOptions: { combineWith: 'AND', prefix: true, fuzzy: false },
        },
        locales: {
          root: {
            translations: {
              button: { buttonText: '搜索', buttonAriaLabel: '搜索' },
              modal: {
                displayDetails: '显示详细内容',
                resetButtonTitle: '清除',
                backButtonTitle: '关闭',
                noResultsText: '没有找到',
                footer: { selectText: '打开', navigateText: '选择', closeText: '关闭' },
              },
            },
          },
        },
      },
    },
  },
})
