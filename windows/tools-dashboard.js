/* Move existing nodes, never copies: IDs, attached event handlers and data remain. */
(function () {
    var csv = document.getElementById('Box_GoogleContactCSVGenerator');
    var automation = document.getElementById('Box_WhatsAppWarmerGroup');
    var verify = document.getElementById('Box_GroupLinkVerify');
    var scheduler = document.getElementById('Box_Scheduler');
    var social = document.getElementById('Box_SocialMediaExtractor');
    if (!csv || !automation || !verify || !scheduler || !social ||
        !automation.parentNode || !social.parentNode) return;
    automation.parentNode.appendChild(csv);
    social.parentNode.appendChild(verify);
    social.parentNode.appendChild(scheduler);
    // Replace only the presentation image; retain original icon as a fallback.
    var icons = [
        'Box_GetGroupMembers','Box_ContactListGrabber','Box_GrabActiveGroupMembers','Box_GrabChatList','Box_PollReport',
        'Box_GetWhatsAppGroupLinksfromweb','Box_AutoGroupJoiner','Box_BulkAddGroupMembers','Box_GroupFinder','Box_BulkGroupGenerator',
        'Box_WhatsAppAutoreplyBot','Box_WhatsAppNumberFilter','Box_WhatsAppWarmer','Box_WhatsAppWarmerGroup','Box_GoogleContactCSVGenerator',
        'Box_GoogleMagDataExtractor','Box_WebsiteEmailMobileExtractor','Box_SocialMediaExtractor','Box_GroupLinkVerify','Box_Scheduler'
    ];
    for (var i = 0; i < icons.length; i++) {
        var box = document.getElementById(icons[i]);
        var image = box && box.getElementsByTagName('img')[0];
        if (!image) continue;
        image.setAttribute('data-original-src', image.getAttribute('src'));
        image.onerror = function () {
            this.onerror = null;
            this.src = this.getAttribute('data-original-src');
        };
        image.src = 'images/was-tools/t' + (i + 1) + '.png';
    }
}());
