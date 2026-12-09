package blue.anika.wolle.ui.common


/**
 * The owner filter of the project and yarn lists, the same as the web's: [Mine] is the signed-in
 * user's own items, [Shared] everybody else's (shared with the user, or an administrator's view)
 * and [User] one owner's. Null (no choice) shows everything. A `me`, `shared` or numeric user id is
 * also what the screens take as their navigation argument and what the website takes as `?owner=`.
 */
sealed interface OwnerChoice {
    data object Mine : OwnerChoice

    data object Shared : OwnerChoice

    data class User(val id: Long) : OwnerChoice
}

/** A navigation argument or URL value as a choice; anything unknown is no filter. */
fun ownerChoiceFromArg(value: String?): OwnerChoice? =
    when (val text = value?.trim()) {
        "me",
        "mine" -> OwnerChoice.Mine
        "shared" -> OwnerChoice.Shared
        else ->
            text
                ?.takeIf { it.length in 1..15 && it.all(Char::isDigit) }
                ?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?.let(OwnerChoice::User)
    }

/**
 * Whether an item owned by [ownerId] passes [choice]. Items without owner info, and every item
 * while the user's own id is unknown (a legacy server), are the user's own.
 */
fun ownerChoiceMatches(choice: OwnerChoice?, ownerId: Long?, currentUserId: Long?): Boolean {
    if (choice == null) return true
    val own = ownerId == null || currentUserId == null || ownerId == currentUserId
    return when (choice) {
        OwnerChoice.Mine -> own
        OwnerChoice.Shared -> !own
        is OwnerChoice.User -> if (own) choice.id == currentUserId else choice.id == ownerId
    }
}

/**
 * The other owners among [badges] (null = own items), once each, by name: the owner chips. Only
 * owners of items the device holds, which are the ones the user may see.
 */
fun ownerOptions(badges: Sequence<OwnerBadgeData?>): List<OwnerBadgeData> =
    badges
        .filterNotNull()
        .distinctBy { it.ownerId }
        .sortedWith(
            compareBy<OwnerBadgeData, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
                .thenBy { it.ownerId }
        )
        .toList()
