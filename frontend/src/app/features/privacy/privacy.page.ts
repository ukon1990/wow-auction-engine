import { ChangeDetectionStrategy, Component } from '@angular/core';
import { PageFrameComponent } from '@ui';

/** How the site handles data: cookieless analytics, the essential cookies and retention (docs/analytics.md). */
@Component({
  selector: 'app-privacy-page',
  imports: [PageFrameComponent],
  template: `
    <ee-page-frame i18n-title="@@privacy.title" title="Privacy" titleId="privacy-title">
      <div class="grid max-w-3xl gap-8 text-on-surface">
        <section
          class="ee-glass grid gap-3 rounded-lg p-inner-padding"
          aria-labelledby="privacy-short"
        >
          <h2
            id="privacy-short"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@privacy.short.title"
          >
            The short version
          </h2>
          <ul class="grid list-disc gap-1.5 pl-5">
            <li i18n="@@privacy.short.cookieless">
              We count visits without cookies and without storing anything in your browser.
            </li>
            <li i18n="@@privacy.short.noIp">
              We never store your IP address, and we cannot tell who you are or follow you from one
              day to the next.
            </li>
            <li i18n="@@privacy.short.cookies">
              Cookies are only used to keep you signed in and to remember your language.
            </li>
            <li i18n="@@privacy.short.noAds">
              No ads, no third-party trackers, and no data sold or shared.
            </li>
          </ul>
        </section>

        <section class="grid gap-3" aria-labelledby="privacy-measure">
          <h2
            id="privacy-measure"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@privacy.measure.title"
          >
            What we measure
          </h2>
          <p i18n="@@privacy.measure.intro">
            To learn which pages are used and how fast they are, your browser sends a small note
            when you open a page or use a feature. Each note holds the kind of page (not its full
            address or your search text), the region, realm, game version and item you looked at,
            your country, your device type, browser, operating system, screen size and connection
            speed in broad groups, the name of the site that linked you here, whether you are signed
            in (not which account), and how long pages take to load.
          </p>
          <p i18n="@@privacy.measure.referrer">
            On the first page you open, it also keeps the page of the other site that linked you
            here when your browser shares it (never its search terms), and the tag of a link we
            posted, such as "ref=reddit".
          </p>
          <p i18n="@@privacy.measure.engaged">
            It also notes how long a page stayed open while you were looking at it.
          </p>
          <p i18n="@@privacy.measure.errors">
            When a request to our server fails, the note also keeps that one request's random id, so
            we can find the failure in our server logs.
          </p>
        </section>

        <section class="grid gap-3" aria-labelledby="privacy-count">
          <h2
            id="privacy-count"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@privacy.count.title"
          >
            How we count visitors
          </h2>
          <p i18n="@@privacy.count.body">
            The server mixes your IP address and browser name with a random value and turns the
            result into a short code. The random value lives only in the server's memory and is
            replaced every day at midnight (UTC), so the code cannot be linked to you or to an
            earlier visit. Your country is looked up from the IP address, which is then thrown away
            and never written down.
          </p>
        </section>

        <section class="grid gap-3" aria-labelledby="privacy-cookies">
          <h2
            id="privacy-cookies"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@privacy.cookies.title"
          >
            Cookies and browser storage
          </h2>
          <p i18n="@@privacy.cookies.body">
            The site needs these to work, so it does not ask for consent: session cookies that keep
            you signed in (only after you sign in, for up to 30 days), a cookie that remembers your
            language (one year), your chosen realm in browser storage, and a random id that lives
            only while the tab is open and links requests in our error logs. None of them are used
            for analytics.
          </p>
        </section>

        <section class="grid gap-3" aria-labelledby="privacy-keep">
          <h2
            id="privacy-keep"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@privacy.keep.title"
          >
            How long we keep it
          </h2>
          <p i18n="@@privacy.keep.body">
            Analytics notes are deleted after 13 months. If you have an account, your email address
            and saved professions stay until you delete the account.
          </p>
          <p i18n="@@privacy.keep.addon">
            Private data you upload from the Tradewright addon stays until you delete it on your
            profile. Anonymous game data you chose to contribute stays after that, no longer linked
            to you.
          </p>
        </section>

        <section class="grid gap-3" aria-labelledby="privacy-choices">
          <h2
            id="privacy-choices"
            class="font-cinzel text-xl font-bold text-primary-container"
            i18n="@@privacy.choices.title"
          >
            Your choices
          </h2>
          <p i18n="@@privacy.choices.body">
            If your browser sends Global Privacy Control, we still count the page you open, but
            without a visitor code, country, device, browser, screen size, connection or the site
            that linked you here. Because analytics cannot be linked to a person, there is nothing
            in them we could show or delete for you. Our legal basis is a legitimate interest in
            keeping the site useful and fast (GDPR Art. 6(1)(f)).
          </p>
          <p>
            <ng-container i18n="@@privacy.contact"
              >Questions or requests about your account:</ng-container
            >
            <a
              class="text-primary underline"
              href="https://github.com/ukon1990/wow-auction-engine/issues"
              rel="noopener"
              >github.com/ukon1990/wow-auction-engine</a
            >
          </p>
        </section>
      </div>
    </ee-page-frame>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PrivacyPage {}
