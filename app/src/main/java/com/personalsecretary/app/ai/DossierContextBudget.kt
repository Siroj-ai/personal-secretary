package com.personalsecretary.app.ai

internal object DossierContextBudget {
    private val sectionHeader = Regex("(?m)^\\[[0-9]+\\. [^\\]]+]$")

    fun fit(dossier: String, maxChars: Int): String {
        if (dossier.length <= maxChars || maxChars <= 0) return dossier.take(maxChars.coerceAtLeast(0))
        val matches = sectionHeader.findAll(dossier).toList()
        if (matches.isEmpty()) return dossier.take(maxChars)

        val preamble = dossier.substring(0, matches.first().range.first).trimEnd()
        val sections = matches.mapIndexed { index, match ->
            val end = matches.getOrNull(index + 1)?.range?.first ?: dossier.length
            dossier.substring(match.range.first, end).trimEnd()
        }
        if (sections.size == 1) {
            val complete = if (preamble.isBlank()) sections.first() else "$preamble\n${sections.first()}"
            return complete.take(maxChars)
        }

        val marker = "\n[… section shortened …]"
        val preambleCost = if (preamble.isBlank()) 0 else preamble.length + 1
        if (preambleCost >= maxChars) return preamble.take(maxChars)
        val headers = sections.map { it.substringBefore('\n') }
        val bodies = sections.map { it.substringAfter('\n', "").trim() }
        val fixedCost = preambleCost + headers.sumOf { it.length + 1 } + (sections.size - 1)
        if (fixedCost >= maxChars) {
            return listOf(preamble.takeIf { it.isNotBlank() }, sections.joinToString("\n") { it.substringBefore('\n') })
                .filterNotNull()
                .joinToString("\n")
                .take(maxChars)
        }

        val bodyBudgets = waterFill(bodies.map(String::length), maxChars - fixedCost)
        val fittedSections = sections.indices.map { index ->
            val header = headers[index]
            val body = bodies[index]
            val contentBudget = bodyBudgets[index]
            val rendered = if (body.length > contentBudget) {
                val markerCost = marker.length.coerceAtMost(contentBudget)
                val excerptBudget = (contentBudget - markerCost).coerceAtLeast(0)
                "$header\n${body.take(excerptBudget)}${if (markerCost > 0) marker.take(markerCost) else ""}"
            } else {
                "$header\n$body"
            }
            rendered
        }.joinToString("\n")

        return listOf(preamble.takeIf { it.isNotBlank() }, fittedSections)
            .filterNotNull()
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .take(maxChars)
    }

    private fun waterFill(lengths: List<Int>, available: Int): List<Int> {
        val allocations = MutableList(lengths.size) { 0 }
        var remaining = available.coerceAtLeast(0)
        val active = lengths.indices.filter { lengths[it] > 0 }.toMutableList()

        while (active.isNotEmpty() && remaining > 0) {
            val fairShare = remaining / active.size
            val shortSections = active.filter { lengths[it] <= fairShare }
            if (shortSections.isNotEmpty()) {
                shortSections.forEach { index ->
                    allocations[index] = lengths[index]
                    remaining -= lengths[index]
                    active.remove(index)
                }
                continue
            }

            val baseShare = remaining / active.size
            var extraChars = remaining % active.size
            active.forEach { index ->
                val allocation = baseShare + if (extraChars-- > 0) 1 else 0
                allocations[index] = allocation
            }
            remaining = 0
        }

        return allocations
    }
}
