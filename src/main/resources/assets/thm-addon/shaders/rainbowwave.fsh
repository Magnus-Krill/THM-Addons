#version 330 core
// Adapted from RusherHack for THM Addons - thanks!
layout(std140) uniform ThmShaderData {
    float time;
    vec2 mouse;
    vec2 resolution;
};

layout(location = 0) out vec4 fragColor;

#ifdef GL_ES
precision mediump float;
#endif
// mods by dist





void main( void )
{

    vec2 uPos = ( gl_FragCoord.xy / resolution.xy );//normalize wrt y axis
    //suPos -= vec2((resolution.x/resolution.y)/2.0, 0.0);//shift origin to center

    uPos.x -=0.5;
    ;

    vec3 color = vec3(0.0);
    float vertColor = 1.0;
    for( float i = 0.0; i < 10.0; ++i )
    {
        float t = time * (0.9);

        uPos.y += sin( uPos.x*(i+1.0) + t+i/2.0 ) * 0.1;
        float fTemp = abs(1.0 / uPos.y / 100.0);
        vertColor += fTemp;
        color += vec3( fTemp*(10.0-i)/10.0, fTemp*i/10.0, pow(fTemp,0.99)*1.5 );
    }

    vec4 color_final = vec4(color, 1.0);
    fragColor = color_final;
}
