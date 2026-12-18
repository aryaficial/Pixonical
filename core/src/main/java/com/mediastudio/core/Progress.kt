package com.mediastudio.core

/** Receives real processing progress. A null fraction means "indeterminate". */
interface Progress {
    fun stage(name: String)
    fun update(fraction: Float?)

    companion object {
        val NONE: Progress = object : Progress {
            override fun stage(name: String) = Unit
            override fun update(fraction: Float?) = Unit
        }
    }
}
