package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.SeriesSoundsRepository
import io.github.gladtbam.koi.core.model.SeriesSounds
import io.github.gladtbam.koi.core.model.Session

/** 存在内存里的 [SeriesSoundsRepository]，[saved] 的键是账号和分组。 */
class FakeSeriesSoundsRepository : SeriesSoundsRepository {
    val saved = mutableMapOf<String, SeriesSounds>()

    override suspend fun load(session: Session, group: String): SeriesSounds =
        saved["${session.key}/$group"] ?: SeriesSounds()

    override suspend fun update(session: Session, group: String, transform: suspend (SeriesSounds) -> SeriesSounds) {
        saved["${session.key}/$group"] = transform(load(session, group))
    }

    override suspend fun clear(accountKey: String) {
        saved.keys.removeAll { it.startsWith("$accountKey/") }
    }
}
