package io.github.gladtbam.koi.core.data.search

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.PageLanguage

/** 手机浏览器里看到的搜索输入框。 */
internal object SearchInputPage {

    fun form(lang: PageLanguage, text: String): String = LanPage.html(
        lang,
        lang.pick("Search on your TV", "在电视上搜索", "在電視上搜尋"),
        """
        <p>${lang.pick("Results appear on the TV as you type.", "边输入，电视上边显示结果。", "邊輸入，電視上邊顯示結果。")}</p>
        <form id="form" method="post" action="/query" autocomplete="off">
          <input type="text" id="text" name="text" value="${LanPage.escape(text)}" maxlength="100" enterkeyhint="search"
            aria-label="${lang.pick("Search", "搜索", "搜尋")}" autocapitalize="none" autocorrect="off" spellcheck="false" autofocus>
          <button type="submit" name="submit" value="1">${lang.pick("Search", "搜索", "搜尋")}</button>
        </form>
        <p id="closed" class="error" hidden>${
            lang.pick(
                "The TV has left the search page. Open it again on the TV, then keep typing here.",
                "电视已离开搜索页。请在电视上重新打开，再继续输入。",
                "電視已離開搜尋頁。請在電視上重新開啟，再繼續輸入。",
            )
        }</p>
        <script>$SCRIPT</script>
        """,
    )

    /**
     * 输入停一小会儿就发给电视。上一次还没发完时不发下一次，发完再发最新的，顺序不会乱；
     * 用输入法拼字时等选好了字再发。
     */
    private val SCRIPT = """
        const box = document.getElementById('text'), closed = document.getElementById('closed');
        let sent = box.value, sending = false, submitted = false, timer;
        async function send() {
          if (sending) return;
          sending = true;
          try {
            while (box.value !== sent || submitted) {
              const text = box.value, body = new URLSearchParams({ text: text, script: '1' });
              if (submitted) body.set('submit', '1');
              submitted = false;
              const answer = await fetch('/query', { method: 'POST', body: body });
              if (!answer.ok) throw new Error();
              sent = text;
              closed.hidden = true;
            }
          } catch (e) {
            closed.hidden = false;
          }
          sending = false;
        }
        function later() { clearTimeout(timer); timer = setTimeout(send, 200); }
        box.addEventListener('input', function (e) { if (!e.isComposing) later(); });
        box.addEventListener('compositionend', later);
        document.getElementById('form').addEventListener('submit', function (e) {
          e.preventDefault(); clearTimeout(timer); submitted = true; send(); box.blur();
        });
    """
}
