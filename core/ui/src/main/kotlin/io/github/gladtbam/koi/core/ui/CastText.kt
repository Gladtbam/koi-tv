package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.PersonKind

/** 演员写演的角色；没写角色的和幕后人员写分工，兼任几种时都写上。 */
@Composable
fun castSubtitle(member: CastMember): String? {
    member.character?.let { return it }
    return member.kinds.mapNotNull { kind ->
        when (kind) {
            PersonKind.ACTOR -> R.string.ui_person_actor
            PersonKind.GUEST_STAR -> R.string.ui_person_guest_star
            PersonKind.DIRECTOR -> R.string.ui_person_director
            PersonKind.WRITER -> R.string.ui_person_writer
            PersonKind.PRODUCER -> R.string.ui_person_producer
            PersonKind.COMPOSER -> R.string.ui_person_composer
            PersonKind.CREATOR -> R.string.ui_person_creator
            PersonKind.OTHER -> null
        }
    }.map { stringResource(it) }.joinToString(" / ").ifEmpty { null }
}
