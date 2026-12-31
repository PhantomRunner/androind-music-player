package dev.violet.music.core.download

enum class DownloadStep { WAITING, LOADING, SAVING, DONE, FAILED }

enum class DownloadProblem {
    NO_LINK,
    WEB_PAGE,
    UNSUPPORTED,
    NOT_FOUND,
    FORBIDDEN,
    REFUSED,
    NO_CONNECTION,

    /** The connection broke and the server cannot continue from the middle. */
    INTERRUPTED,
    NO_SPACE,
    DAMAGED,
    EMPTY_ARCHIVE,
    FAILED,
}

/** A link that was checked but not downloaded yet. */
data class LinkPreview(
    val url: String,
    val name: String,
    val kind: FileKind,
    val size: Long? = null,
    /** The very same file is already on the phone. */
    val exists: Boolean = false,
)

/** One link the listener chose to download. */
data class Download(
    val key: String,
    val url: String,
    val name: String,
    val wifiOnly: Boolean = false,
    val step: DownloadStep = DownloadStep.WAITING,
    /** The number that Android gave to this download. */
    val systemId: Long = 0,
    /** The unfinished file. A new one for every attempt, because Android renames a file whose name is taken. */
    val file: String = "",
    val attempts: Int = 0,
    val saved: Int = 0,
    val alreadyThere: Int = 0,
    val problem: DownloadProblem? = null,
    val received: Long = 0,
    val total: Long? = null,
) {
    val loading get() = step == DownloadStep.WAITING || step == DownloadStep.LOADING
    val finished get() = step == DownloadStep.DONE || step == DownloadStep.FAILED
}

class DownloadException(val problem: DownloadProblem, cause: Throwable? = null) :
    java.io.IOException(problem.name, cause)
