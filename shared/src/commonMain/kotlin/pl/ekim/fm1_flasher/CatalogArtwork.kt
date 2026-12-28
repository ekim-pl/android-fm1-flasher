package pl.ekim.fm1_flasher

/** GitHub's blob page is HTML. Fetch the corresponding raw file directly. */
fun rawArtworkUrl(url: String): String {
    val match = githubBlob.matchEntire(url) ?: return url
    val (repo, path) = match.destructured
    return "https://raw.githubusercontent.com/$repo/$path"
}

private val githubBlob = Regex("""https://github\.com/([\w.-]+/[\w.-]+)/blob/([^?#]+)(?:\?raw=(?:true|1))?""")

/** Catalogs may identify an image at the publisher's origin or in their GitHub repository. */
fun CatalogSource.permitsEntryArtwork(entry: CatalogEntry, address: String): Boolean {
    if (entry.sourceId != id) return false
    if (permitsArtwork(address)) return true
    if (!builtin || address != entry.cardUrl?.let(::rawArtworkUrl)) return false
    val clean = runCatching { UrlScope.canonical(address) }.getOrNull() ?: return false
    if (clean != address) return false

    val repo = entry.repo
    if (validRepo(repo)) {
        val rawPath = clean.removePrefix("https://raw.githubusercontent.com/")
        if (rawPath != clean && rawPath.startsWith("$repo/", ignoreCase = true)) return true

        val owner = repo.substringBefore('/').lowercase()
        val project = repo.substringAfter('/')
        if (UrlScope.contains("https://$owner.github.io/$project/", clean)) return true
        if (project.equals("$owner.github.io", ignoreCase = true) &&
            UrlScope.contains("https://$owner.github.io/", clean)) return true
    }

    val site = entry.site?.substringBefore('#')?.substringBefore('?') ?: return false
    val publisher = runCatching { UrlScope.canonical(site) }.getOrNull() ?: return false
    val host = publisher.removePrefix("https://").substringBefore('/')
    val catalogHost = baseUrl.removePrefix("https://").substringBefore('/')
    if (host == catalogHost) return false
    // Repository hosts and GitHub Pages have independent publishers on the same origin.
    if (host.endsWith(".github.io")) {
        val project = publisher.removePrefix("https://$host/").substringBefore('/')
        return project.isNotEmpty() && UrlScope.contains("https://$host/$project/", clean)
    }
    return host.contains('.') && host !in setOf("github.com", "raw.githubusercontent.com", "gist.github.com") &&
        UrlScope.contains("https://$host/", clean)
}
