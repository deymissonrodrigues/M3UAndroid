package com.m3u.data.repository.discover

/**
 * "Tratamento de Choque" has two seasons, but is mostly sold in five, with some episodes in
 * another order. Counting cannot undo that, so the order is written down: the episodes go back to
 * their original seasons, where names and pictures are found by their numbers.
 */
object OriginalOrder {
    private const val ANGER_MANAGEMENT = 42878

    private val second = (1..20).toList() + listOf(22, 24)
    private val third = listOf(25, 21, 26, 23)

    /** What each episode of the seasons sold as two, three, four and five is in season two. */
    private val brazil = listOf(second, third + (27..46), (47..70).toList(), (71..90).toList())
    private val america = listOf(second, third + (27..44), (45..68).toList(), (69..90).toList())

    fun arrange(tmdbId: Int?, episodes: List<ContentEpisode>): List<ContentEpisode> {
        if (tmdbId != ANGER_MANAGEMENT) return episodes
        val last = episodes.groupBy { it.season }.mapValues { (_, all) -> all.maxOf { it.number } }
        // With two seasons it is the original already.
        if (last.keys.none { it > 2 }) return episodes
        val order = listOf(brazil, america).filter { seasons ->
            last.all { (season, number) ->
                season <= 1 || number <= (seasons.getOrNull(season - 2)?.size ?: 0)
            }
        }.let { fitting ->
            // Only the longest season tells the two apart.
            fitting.singleOrNull() ?: brazil.takeIf { it in fitting }
        } ?: return episodes
        return episodes.map { episode ->
            val number = order.getOrNull(episode.season - 2)?.getOrNull(episode.number - 1)
                ?: return@map episode
            episode.copy(
                season = 2,
                number = number,
                title = episode.title.ifBlank { names[number].orEmpty() },
            )
        }.sortedWith(compareBy({ it.season }, { it.number }))
    }

    /** The Brazilian names, for lists that send none. The missing ones come from TMDB. */
    private val names = mapOf(
        21 to "Charlie e a nova terapeuta",
        22 to "Charlie e Kate começam uma pesquisa de sexo",
        23 to "Charlie e o gigolô secreto",
        24 to "Charlie e a nova amizade colorida",
        25 to "Charlie e o sexo virtual no aeroporto",
        26 to "Charlie e a nerd gostosa",
        27 to "Charlie namora a irmã de um serial killer",
        28 to "Charlie e o paciente infiel",
        29 to "Charlie e o atropelamento",
        30 to "Charlie e a virgem",
        31 to "Charlie acaba com a vida sexual da ex",
        32 to "Charlie e a rebelião na cadeia",
        33 to "Charlie e Kate transam por dinheiro",
        34 to "Charlie e o flagrante",
        35 to "Charlie faz a festa rolar",
        36 to "Charlie e a estudante universitária",
        37 to "Novo parceiro de estudo de Charlie",
        38 to "Charlie e a viciada em sexo",
        39 to "Charlie e a prostituta",
        40 to "Charlie e o diabo",
        41 to "Charlie, Sean e a batalha das ex",
        42 to "Charlie ajuda Lacey a ficar rica",
        43 to "Charlie perde a virgindade de novo",
        44 to "Charlie transa pela ciência",
        47 to "Charlie e a intervenção do pijama",
        48 to "Charlie junta Jordan com um serial killer",
        49 to "Charlie e as gêmeas",
        50 to "Charlie e Sean brigam por uma mulher",
        51 to "Charlie e a última tentação de Eugênio",
        52 to "Charlie e a latina gostosa",
        53 to "Charlie e a filha do oficial da condicional",
        54 to "Charlie e a pontuação no aplicativo",
        55 to "Charlie e Jordan vão para a cadeia",
        56 to "Charlie e a prostituta revirginada",
        57 to "Charlie pega Jordan no pulo",
        58 to "Charlie passa a noite com Lacey",
        59 to "Charlie transa com a namorada de um preso",
        61 to "Charlie, Lacey e o encanador perigoso",
        63 to "Charlie e a irmã selvagem de Sean",
        64 to "Charlie e o ménage",
        65 to "Charlie e a stripper da desgraça",
        66 to "Charlie testa sua força de vontade",
        67 to "Charlie e o terapeuta médium",
        68 to "Charlie se coloca entre Sean e Jordan",
        69 to "Charlie se mete com a diretora gostosa",
        70 to "Charlie e o segredinho sujo da diretora",
        71 to "Charlie e o temperamento da perdição",
        72 to "Charlie contra o lixeiro",
        73 to "Charlie e o caso da gostosa curiosa",
        74 to "Charlie e a caloura da república",
        75 to "Charlie brinca de esconde-esconde",
        76 to "Charlie e a vingança da nerd gostosa",
        77 to "Charlie e a maldição do punho voador",
        78 to "Charlie e a casa das prostitutas",
        79 to "Charlie droga Patrick",
        80 to "Charlie e Lacey correm atrás da grana",
        81 to "Charlie e o Dia de Ação de Graças terrível, horrível, espantoso e horroroso",
        82 to "Charlie tenta a sorte em Las Vegas",
        83 to "Charlie e o retorno da amante do perigo",
        85 to "Charlie e a vida de sonho",
        86 to "Charlie e a oponente à altura",
        88 to "Charlie e a católica gostosa",
        89 to "Charlie e o voto da linda Minerva",
        90 to "Charlie e o centésimo episódio",
    )
}
