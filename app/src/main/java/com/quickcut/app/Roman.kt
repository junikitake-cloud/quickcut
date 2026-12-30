package com.quickcut.app

/** हिंदी शब्द को Roman अक्षरों (Hinglish) में बदलता है */
object Roman {
    private val vowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o"
    )
    private val matras = mapOf(
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ॉ' to "o"
    )
    private val consonants = "क:k ख:kh ग:g घ:gh ङ:n च:ch छ:chh ज:j झ:jh ञ:n ट:t ठ:th ड:d ढ:dh ण:n त:t थ:th द:d ध:dh न:n प:p फ:ph ब:b भ:bh म:m य:y र:r ल:l व:v श:sh ष:sh स:s ह:h"
        .split(" ").associate { it[0] to it.substring(2) }

    private class Syllable(var head: String, var vowel: String, var inherent: Boolean, var tail: String = "")

    fun convert(word: String): String {
        val parts = mutableListOf<Syllable>()
        for (c in word) {
            when {
                c in consonants -> parts.add(Syllable(consonants.getValue(c), "a", true))
                c in vowels -> parts.add(Syllable("", vowels.getValue(c), false))
                c in matras -> parts.lastOrNull()?.let { it.vowel = matras.getValue(c); it.inherent = false }
                c == '्' -> parts.lastOrNull()?.let { it.vowel = ""; it.inherent = false }
                c == 'ं' || c == 'ँ' -> parts.lastOrNull()?.let { it.tail = "n" }
                c == '़' -> parts.lastOrNull()?.let {
                    it.head = when (it.head) { "j" -> "z"; "ph" -> "f"; "d" -> "r"; "dh" -> "rh"; else -> it.head }
                }
                else -> parts.add(Syllable(c.toString(), "", false))
            }
        }
        // आख़िरी और बीच का मौन 'a' हटाएँ (जैसे "करना" = karna)
        for (i in parts.indices.reversed()) {
            val s = parts[i]
            if (!s.inherent || s.tail.isNotEmpty() || i == 0) continue
            val last = i == parts.lastIndex
            val middle = !last && parts[i - 1].vowel.isNotEmpty() &&
                parts[i + 1].head.isNotEmpty() && parts[i + 1].vowel.isNotEmpty()
            if (last || middle) s.vowel = ""
        }
        return parts.joinToString("") { it.head + it.vowel + it.tail }
    }
}
