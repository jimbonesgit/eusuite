/* euoffice — the name the editor shows (window titles, About, messages).
 * Collabora's apps load this file before global.js when a branding folder is
 * given to configure (--with-app-branding, browser/Makefile.am copies
 * branding* into the bundle). Upstream's own code is not edited for this.
 *
 * Trademarks (euoffice/CLAUDE.md): euoffice is a modified build, so it may
 * not call itself Collabora Office or LibreOffice; it may say truly what it
 * is built on (About: "built on Collabora Office, LibreOffice technology").
 */
window.brandProductName = 'euoffice';
/* The About dialog's link: the source it is built from, said truly. */
window.brandProductURL = 'https://www.collaboraoffice.com/';
/* Help › FAQ stays Collabora's own help pages (true: the editor is theirs). */
