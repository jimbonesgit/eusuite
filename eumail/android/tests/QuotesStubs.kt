// Small stand-ins for what upstream's EmailTextToHtml asks of the app (its injector and the reader's style names),
// so that upstream's own plain-text conversion runs on this computer in quotes_test.sh. Not laid into the app.
package app.k9mail.legacy.di

import net.thunderbird.feature.mail.message.reader.api.css.CssClassNameProvider
import net.thunderbird.feature.mail.message.reader.api.css.CssVariableNameProvider

object DI {
    val classes = object : CssClassNameProvider {
        override val plainTextMessagePreClassName = "eu-plain"
    }
    val variables = object : CssVariableNameProvider {
        override val blockquoteDefaultBorderLeftColor = "--eu-quote"
    }
    inline fun <reified T : Any> get(): T = (if (T::class == CssClassNameProvider::class) classes else variables) as T
}
