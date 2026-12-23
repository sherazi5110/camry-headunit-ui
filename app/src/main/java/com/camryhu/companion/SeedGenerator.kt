package com.camryhu.companion

import kotlin.random.Random

/**
 * Mad-Libs seeds for the tiny LLM: every prompt gets a random character, road-trip situation,
 * object, place, twist and tone, so SmolLM2-135M writes about something new each time.
 *
 * Prompts must stay short: n_ctx = 128 and max_tokens = 80 leave 47 tokens for the prompt,
 * and the ChatML wrapper takes ~10 of them. So there is no system line: the persona ("Pip, a
 * cheeky car buddy") is a few words inside each request instead.
 */
class SeedGenerator(private val rng: Random = Random.Default) {

    data class Seeds(
        val who: String, val situation: String, val thing: String, val place: String,
        val twist: String, val tone: String, val hook: String,
    )

    data class Prompt(val kind: LineKind, val text: String, val seeds: Seeds)

    private val recent = HashMap<String, ArrayDeque<String>>()

    /** Random choice that skips the last few picks from the same list. */
    private fun pick(name: String, pool: List<String>, memory: Int = 6): String {
        val last = recent.getOrPut(name) { ArrayDeque() }
        val options = pool.filter { it !in last }.ifEmpty { pool }
        val choice = options[rng.nextInt(options.size)]
        last.addLast(choice)
        while (last.size > memory) last.removeFirst()
        return choice
    }

    fun seeds() = Seeds(
        who = pick("who", CHARACTERS), situation = pick("situation", SITUATIONS), thing = pick("thing", OBJECTS),
        place = pick("place", PLACES), twist = pick("twist", TWISTS), tone = pick("tone", TONES),
        hook = pick("hook", HOOKS),
    )

    fun build(kind: LineKind): Prompt {
        val s = seeds()
        val templates = TEMPLATES.getValue(kind)
        val msg = fill(templates[rng.nextInt(templates.size)], s)
        return Prompt(kind, chatml(msg), s)
    }

    /** A shorter prompt for when the token budget is tight. */
    fun shorter(kind: LineKind): Prompt {
        val s = seeds()
        val msg = when (kind) {
            LineKind.JOKE -> "Short joke about ${s.who}."
            LineKind.GOSSIP -> "Silly gossip about ${s.who}."
            LineKind.STORY -> "Tiny story: ${s.who} and ${s.thing}."
            LineKind.ATTENTION -> "Cheekily ask the driver to listen."
        }
        return Prompt(kind, chatml(msg), s)
    }

    private fun fill(t: String, s: Seeds) = t
        .replace("{who}", s.who).replace("{situation}", s.situation).replace("{thing}", s.thing)
        .replace("{place}", s.place).replace("{twist}", s.twist).replace("{tone}", s.tone).replace("{hook}", s.hook)

    companion object {
        fun chatml(user: String): String = "<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"

        val TEMPLATES = mapOf(
            LineKind.JOKE to listOf(
                "Tell a {tone} joke about {who} {situation}.",
                "One-line joke: {who} finds {thing} at {place}.",
                "Make a pun about {thing} and a long drive.",
            ),
            LineKind.GOSSIP to listOf(
                "Share {tone} gossip: {who} at {place}, {twist}.",
                "Whisper silly gossip about {who} {situation}.",
                "Gossip: what {who} did with {thing}, {twist}.",
            ),
            LineKind.STORY to listOf(
                "Two-sentence {tone} story: {who} {situation}, {twist}.",
                "Tiny story: {who} loses {thing} at {place}, {twist}.",
                "Very short story about {who} and {thing}.",
            ),
            LineKind.ATTENTION to listOf(
                "As a cheeky car buddy, ask the driver to hear {hook} about {who}. Eyes on the road!",
                "Cutely ask the passengers if they want {hook} about {thing}.",
                "You are a bored car buddy {situation}. Ask for attention.",
            ),
        )

        val CHARACTERS = listOf(
            "a road train driver", "a cheeky galah", "a kangaroo with a GPS", "the servo cashier", "a sleepy crocodile",
            "the sat-nav lady", "a lost caravan", "a grey nomad couple", "the car's cupholder", "a dingo in sunglasses",
            "the windscreen wiper", "a nervous traffic cone", "a pelican with a map", "the spare tyre", "a polite emu",
            "a wizard who sells car insurance", "a goanna on holiday", "the radio DJ", "a mango with big dreams",
            "the car wash brushes", "a bush fly named Kevin", "a camel from the centre", "the parking meter",
            "a ute that wants to be a sports car", "a cockatoo who learned to whistle the indicator", "the moon",
        )
        val SITUATIONS = listOf(
            "stuck behind a road train", "lost on the way to the servo", "waiting at the roadworks lollipop sign",
            "when the air-con broke", "counting cows out the window", "after the GPS said turn into a lake",
            "with a flat tyre near nowhere", "singing too loud in traffic", "trying to parallel park", "in a car wash",
            "on a 900 km drive", "eating a pie while driving", "at a drive-through", "chasing the sunset",
            "during a dust storm", "hearing a weird rattle", "on a school run", "looking for a toilet stop",
        )
        val OBJECTS = listOf(
            "a meat pie", "a rubber duck", "a melted chocolate bar", "a pair of thongs", "a paper map",
            "a squeaky dashboard", "a lost sunglasses case", "a jar of pickles", "a fuzzy dice", "a road atlas",
            "a mango", "an esky", "a single sock", "a fly swatter", "a karaoke microphone", "a sausage sizzle",
        )
        val PLACES = listOf(
            "the servo", "a truck stop", "the river town", "the car park", "a roundabout", "the big pineapple",
            "a drive-through", "the beach", "a caravan park", "the car wash", "a rest stop", "the outback",
            "the supermarket", "the city", "a bush campsite", "the bakery",
        )
        val TWISTS = listOf(
            "but it was all a dream", "and nobody noticed", "because of one sneeze", "then it rained frogs",
            "and the cat was in charge", "but it was a Tuesday", "and everyone clapped", "until a galah said no",
            "and it became famous", "but the map was upside down", "then the radio started singing back",
            "and it learned to whistle", "but it was secretly a robot", "and it ended in a dance-off",
        )
        val TONES = listOf("silly", "cheeky", "sweet", "dramatic", "mysterious", "cosy", "goofy")
        val HOOKS = listOf(
            "some juicy gossip", "a terrible pun", "a tiny story", "a silly song", "a road-trip riddle",
            "a joke about cows", "a secret", "a dance move",
        )
    }
}
