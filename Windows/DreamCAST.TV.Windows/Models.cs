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

public static class XtreamJson
{
    public static readonly System.Text.Json.JsonSerializerOptions Options = Create();
    private static System.Text.Json.JsonSerializerOptions Create()
    {
        var options = new System.Text.Json.JsonSerializerOptions
        {
            NumberHandling = JsonNumberHandling.AllowReadingFromString
        };
        options.Converters.Add(new FlexibleStringConverter());
        return options;
    }
}

public sealed class FlexibleStringConverter : JsonConverter<string>
{
    public override bool HandleNull => true;
    public override string Read(ref System.Text.Json.Utf8JsonReader reader, System.Type typeToConvert, System.Text.Json.JsonSerializerOptions options)
    {
        if (reader.TokenType == System.Text.Json.JsonTokenType.Null) return "";
        if (reader.TokenType == System.Text.Json.JsonTokenType.String) return reader.GetString() ?? "";
        using var doc = System.Text.Json.JsonDocument.ParseValue(ref reader);
        return doc.RootElement.ToString();
    }
    public override void Write(System.Text.Json.Utf8JsonWriter writer, string value, System.Text.Json.JsonSerializerOptions options)
        => writer.WriteStringValue(value);
}
