// Contrato entre o app e o plugin do YouTube. Só tipos do Java aqui: este módulo é carregado
// pelo app e o plugin compila contra ele sem empacotá-lo (compileOnly).
plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
