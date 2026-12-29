/** 搜索用的分词：英文按单词，中文按单字和相邻的两个字，不然只搜得到整句的开头。 */
export function tokenize(text: string): string[] {
  const words: string[] = []
  for (const part of text.toLowerCase().match(/[\p{Script=Han}]+|[\p{L}\p{N}.]+/gu) ?? []) {
    if (!/\p{Script=Han}/u.test(part)) {
      words.push(part.replace(/^\.+|\.+$/g, ''))
      continue
    }
    for (let i = 0; i < part.length; i++) {
      words.push(part[i])
      if (i + 1 < part.length) words.push(part.slice(i, i + 2))
    }
  }
  return words.filter(Boolean)
}
