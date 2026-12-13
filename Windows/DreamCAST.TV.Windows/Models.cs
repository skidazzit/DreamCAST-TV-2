using System.Text.Json.Serialization;

namespace DreamCAST.TV.Windows;

public sealed class XtreamCategory
{
    [JsonPropertyName("category_id")] public string Id { get; set; } = "";
    [JsonPropertyName("category_name")] public string Name { get; set; } = "";
}

public sealed class XtreamChannel
{
    [JsonPropertyName("stream_id")] public int StreamId { get; set; }
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("category_id")] public string CategoryId { get; set; } = "";
    [JsonPropertyName("epg_channel_id")] public string EpgChannelId { get; set; } = "";
    [JsonPropertyName("stream_icon")] public string Icon { get; set; } = "";
}

public sealed record ProviderSession(Uri BaseUri, string Username, string Password);
