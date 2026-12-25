/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package extension

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Pushbell: generates res/xml/shortcuts.xml from a template, substituting the
 * literal applicationId. The static-shortcut parser does not resolve string
 * resource references in android:targetPackage, so it must be a literal that
 * follows pushbell.properties (applicationId + build-type suffix).
 */
abstract class GenerateShortcutsTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:PathSensitive(PathSensitivity.RELATIVE)
    @get:InputFile
    abstract val templateFile: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @TaskAction
    fun action() {
        val target = File(outputDirectory.get().asFile, "xml/shortcuts.xml")
        target.parentFile.mkdirs()
        target.writeText(
            templateFile.get().asFile.readText()
                .replace("__PUSHBELL_APPLICATION_ID__", applicationId.get())
        )
    }
}
