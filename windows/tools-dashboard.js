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
}());
